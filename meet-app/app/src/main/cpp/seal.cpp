// The hook that seals every sound and picture frame before it leaves the phone and opens it on arrival, inside the
// call library (org.webrtc). The sealing itself is done in Kotlin (call/SFrame.kt, the same bytes as the browsers);
// this file only hands each frame over and back.
//
// The call library is built with its own copy of the C++ library, so nothing of ours may share C++ types with it.
// Only plain pointers and plain structs cross the line, laid out the way the library's classes are
// (api/frame_transformer_interface.h, api/ref_count.h of the same release):
//   FrameTransformerInterface: AddRef, Release, ~ (two entries), Transform, RegisterTransformedFrameCallback,
//     RegisterTransformedFrameSinkCallback, UnregisterTransformedFrameCallback, UnregisterTransformedFrameSinkCallback
//   TransformableFrameInterface: ~ (two entries), GetData, SetData, GetPayloadType, CanSetPayloadType,
//     SetPayloadType, GetSsrc, ...
//   TransformedFrameCallback: AddRef, Release, ~ (two entries), OnTransformedFrame, StartShortCircuiting
#include <jni.h>
#include <dlfcn.h>
#include <pthread.h>
#include <atomic>
#include <cstdint>
#include <cstring>
#include <mutex>

namespace {

struct Bytes { const uint8_t* p; size_t n; };   // std::span<const uint8_t>

// the library's objects, reached only through their tables of functions
struct Frame;
struct FrameFns {
  void (*dtor)(Frame*); void (*del)(Frame*);
  Bytes (*getData)(const Frame*); void (*setData)(Frame*, Bytes);
  uint8_t (*payloadType)(const Frame*); bool (*canSetPt)(const Frame*); void (*setPt)(Frame*, uint8_t);
  uint32_t (*ssrc)(const Frame*);
};
struct Frame { const FrameFns* fns; };

struct Callback;
struct CallbackFns {
  void (*addRef)(const Callback*); int (*release)(const Callback*);
  void (*dtor)(Callback*); void (*del)(Callback*);
  void (*onFrame)(Callback*, void* frame);
};
struct Callback { const CallbackFns* fns; };

// How the library passes a frame (std::unique_ptr): in one register when its C++ library was built that way, else
// as the address of a slot holding it. Found once from the first frame: a frame starts with the address of its
// table of functions, which lies inside the library; a slot holds the address of the frame, which doesn't.
std::atomic<int> byRegister{-1};
bool inLibrary(const void* p) {
  Dl_info i; if (!p || !dladdr(p, &i) || !i.dli_fname) return false;
  return strstr(i.dli_fname, "jingle_peerconnection") != nullptr;
}
Frame* take(void* arg) {
  if (byRegister.load() < 0) byRegister.store(inLibrary(*(void**)arg) ? 1 : 0);
  if (byRegister.load() == 1) return (Frame*)arg;
  Frame** slot = (Frame**)arg; Frame* f = *slot; *slot = nullptr; return f;   // the caller still tidies its slot
}
void give(Callback* cb, Frame* f) {
  if (byRegister.load() == 1) { cb->fns->onFrame(cb, f); return; }
  Frame* slot = f;
  cb->fns->onFrame(cb, &slot);
  if (slot) slot->fns->del(slot);
}

JavaVM* vm = nullptr;
jmethodID runId = nullptr;
pthread_key_t attached;
JNIEnv* env() {
  JNIEnv* e = nullptr;
  if (vm->GetEnv((void**)&e, JNI_VERSION_1_6) == JNI_OK) return e;
  if (vm->AttachCurrentThread(&e, nullptr) != JNI_OK) return nullptr;
  pthread_setspecific(attached, e);   // let go of the thread when the library ends it
  return e;
}

struct Seal;
struct SealFns {
  void (*addRef)(const Seal*); int (*release)(const Seal*);
  void (*dtor)(Seal*); void (*del)(Seal*);
  void (*transform)(Seal*, void* frame);
  void (*registerCb)(Seal*, Callback** cb);
  void (*registerSinkCb)(Seal*, Callback** cb, uint32_t ssrc);
  void (*unregisterCb)(Seal*);
  void (*unregisterSinkCb)(Seal*, uint32_t ssrc);
};

constexpr int SINKS = 8;
struct Seal {
  const SealFns* fns;
  mutable std::atomic<int> refs{1};
  jobject owner;                       // the Kotlin side (call/Seal.kt)
  std::mutex lock;
  Callback* cb = nullptr;
  uint32_t sinkSsrc[SINKS] = {};
  Callback* sink[SINKS] = {};
};

void hold(Callback* c) { if (c) c->fns->addRef(c); }
void drop(Callback* c) { if (c) c->fns->release(c); }

void sAddRef(const Seal* s) { s->refs.fetch_add(1); }
void sDtor(Seal* s) {
  drop(s->cb); for (auto& c : s->sink) drop(c);
  if (JNIEnv* e = env()) e->DeleteGlobalRef(s->owner);
}
void sDel(Seal* s) { sDtor(s); delete s; }
int sRelease(const Seal* s) { if (s->refs.fetch_sub(1) == 1) { sDel(const_cast<Seal*>(s)); return 0; } return 1; }

void sTransform(Seal* s, void* arg) {
  Frame* f = take(arg);
  if (!f) return;
  Callback* cb = nullptr;
  {
    std::lock_guard<std::mutex> g(s->lock);
    uint32_t ssrc = f->fns->ssrc(f);
    for (int k = 0; k < SINKS && !cb; k++) if (s->sink[k] && s->sinkSsrc[k] == ssrc) cb = s->sink[k];
    if (!cb) cb = s->cb;
    if (!cb) for (auto c : s->sink) if (c) { cb = c; break; }
    hold(cb);
  }
  bool keep = false;
  JNIEnv* e = cb ? env() : nullptr;
  if (e) {
    Bytes d = f->fns->getData(f);
    jbyteArray in = e->NewByteArray((jsize)d.n);
    if (in) {
      e->SetByteArrayRegion(in, 0, (jsize)d.n, (const jbyte*)d.p);
      auto out = (jbyteArray)e->CallObjectMethod(s->owner, runId, in);
      if (e->ExceptionCheck()) e->ExceptionClear();
      if (out) {
        jsize n = e->GetArrayLength(out);
        jbyte* b = e->GetByteArrayElements(out, nullptr);
        if (b) { f->fns->setData(f, Bytes{(const uint8_t*)b, (size_t)n}); e->ReleaseByteArrayElements(out, b, JNI_ABORT); keep = true; }
        e->DeleteLocalRef(out);
      }
      e->DeleteLocalRef(in);
    }
  }
  if (keep) give(cb, f); else f->fns->del(f);   // nothing readable leaves, and nothing unopened is played
  drop(cb);
}
void sRegister(Seal* s, Callback** cb) {
  std::lock_guard<std::mutex> g(s->lock);
  hold(*cb); drop(s->cb); s->cb = *cb;
}
void sRegisterSink(Seal* s, Callback** cb, uint32_t ssrc) {
  std::lock_guard<std::mutex> g(s->lock);
  int at = -1;
  for (int k = 0; k < SINKS; k++) if (s->sink[k] && s->sinkSsrc[k] == ssrc) at = k;
  for (int k = 0; k < SINKS && at < 0; k++) if (!s->sink[k]) at = k;
  if (at < 0) return;
  hold(*cb); drop(s->sink[at]); s->sink[at] = *cb; s->sinkSsrc[at] = ssrc;
}
void sUnregister(Seal* s) { std::lock_guard<std::mutex> g(s->lock); drop(s->cb); s->cb = nullptr; }
void sUnregisterSink(Seal* s, uint32_t ssrc) {
  std::lock_guard<std::mutex> g(s->lock);
  for (int k = 0; k < SINKS; k++) if (s->sink[k] && s->sinkSsrc[k] == ssrc) { drop(s->sink[k]); s->sink[k] = nullptr; }
}

const SealFns sealFns = { sAddRef, sRelease, sDtor, sDel, sTransform, sRegister, sRegisterSink, sUnregister, sUnregisterSink };

}  // namespace

extern "C" {
__attribute__((visibility("default"))) jint JNI_OnLoad(JavaVM* v, void*) {
  vm = v;
  pthread_key_create(&attached, [](void*) { vm->DetachCurrentThread(); });
  JNIEnv* e = nullptr;
  if (v->GetEnv((void**)&e, JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
  jclass c = e->FindClass("com/olexweb/meet/app/call/Seal");
  if (!c) return JNI_ERR;
  runId = e->GetMethodID(c, "run", "([B)[B");
  return JNI_VERSION_1_6;
}
__attribute__((visibility("default"))) jlong Java_com_olexweb_meet_app_call_Seal_make(JNIEnv* e, jobject self) {
  Seal* s = new Seal();
  s->fns = &sealFns;
  s->owner = e->NewGlobalRef(self);
  return (jlong)(intptr_t)s;
}
__attribute__((visibility("default"))) void Java_com_olexweb_meet_app_call_Seal_free(JNIEnv*, jobject, jlong p) {
  Seal* s = (Seal*)(intptr_t)p; if (s) s->fns->release(s);
}
}
