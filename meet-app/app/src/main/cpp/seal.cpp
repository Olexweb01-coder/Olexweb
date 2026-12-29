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
// On 64-bit ARM phones the library is built with "relative" tables of functions: each entry is a 4-byte distance from
// the start of the table, not an 8-byte address (look at Java_org_webrtc_RtpSender_nativeSetFrameTransformer there:
// ldrsw + add + blr). Elsewhere (32-bit ARM, x86) entries are plain addresses. Both the library's tables we read and
// the table we hand it follow the form the library uses, or the library jumps to a wrong address.
#include <jni.h>
#include <dlfcn.h>
#include <pthread.h>
#include <atomic>
#include <cstdint>
#include <cstring>
#include <mutex>

namespace {

struct Bytes { const uint8_t* p; size_t n; };   // std::span<const uint8_t>

#if defined(__aarch64__)
constexpr bool kRelative = true;
#else
constexpr bool kRelative = false;
#endif

// entry i of the table of functions of an object of the library
template <class F> F entry(const void* obj, int i) {
  const char* t = *(const char* const*)obj;
  if (kRelative) return (F)(t + *(const int32_t*)(t + 4 * i));
  return ((const F*)t)[i];
}

// the library's objects, reached only through their tables of functions
struct Frame { const void* table; };
enum { F_DEL = 1, F_GET = 2, F_SET = 3, F_SSRC = 7 };
void frameDel(Frame* f) { entry<void (*)(Frame*)>(f, F_DEL)(f); }
Bytes frameData(const Frame* f) { return entry<Bytes (*)(const Frame*)>(f, F_GET)(f); }
void frameSet(Frame* f, Bytes b) { entry<void (*)(Frame*, Bytes)>(f, F_SET)(f, b); }
uint32_t frameSsrc(const Frame* f) { return entry<uint32_t (*)(const Frame*)>(f, F_SSRC)(f); }

struct Callback { const void* table; };
enum { C_ADDREF = 0, C_RELEASE = 1, C_ON = 4 };
void cbOn(Callback* c, void* frame) { entry<void (*)(Callback*, void*)>(c, C_ON)(c, frame); }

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
  if (byRegister.load() == 1) { cbOn(cb, f); return; }
  Frame* slot = f;
  cbOn(cb, &slot);
  if (slot) frameDel(slot);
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

constexpr int SINKS = 8;
struct Seal {
  const void* table;                   // our table of functions, in the library's form (sealTable below)
  mutable std::atomic<int> refs{1};
  jobject owner;                       // the Kotlin side (call/Seal.kt)
  std::mutex lock;
  Callback* cb = nullptr;
  uint32_t sinkSsrc[SINKS] = {};
  Callback* sink[SINKS] = {};
};

void hold(Callback* c) { if (c) entry<void (*)(const Callback*)>(c, C_ADDREF)(c); }
void drop(Callback* c) { if (c) entry<int (*)(const Callback*)>(c, C_RELEASE)(c); }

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
    uint32_t ssrc = frameSsrc(f);
    for (int k = 0; k < SINKS && !cb; k++) if (s->sink[k] && s->sinkSsrc[k] == ssrc) cb = s->sink[k];
    if (!cb) cb = s->cb;
    if (!cb) for (auto c : s->sink) if (c) { cb = c; break; }
    hold(cb);
  }
  bool keep = false;
  JNIEnv* e = cb ? env() : nullptr;
  if (e) {
    Bytes d = frameData(f);
    jbyteArray in = e->NewByteArray((jsize)d.n);
    if (in) {
      e->SetByteArrayRegion(in, 0, (jsize)d.n, (const jbyte*)d.p);
      auto out = (jbyteArray)e->CallObjectMethod(s->owner, runId, in);
      if (e->ExceptionCheck()) e->ExceptionClear();
      if (out) {
        jsize n = e->GetArrayLength(out);
        jbyte* b = e->GetByteArrayElements(out, nullptr);
        if (b) { frameSet(f, Bytes{(const uint8_t*)b, (size_t)n}); e->ReleaseByteArrayElements(out, b, JNI_ABORT); keep = true; }
        e->DeleteLocalRef(out);
      }
      e->DeleteLocalRef(in);
    }
  }
  if (keep) give(cb, f); else frameDel(f);   // nothing readable leaves, and nothing unopened is played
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

// AddRef, Release, ~ (two entries), Transform, RegisterTransformedFrameCallback, RegisterTransformedFrameSinkCallback,
// UnregisterTransformedFrameCallback, UnregisterTransformedFrameSinkCallback
const void* const sealFns[] = { (void*)sAddRef, (void*)sRelease, (void*)sDtor, (void*)sDel, (void*)sTransform, (void*)sRegister,
                                (void*)sRegisterSink, (void*)sUnregister, (void*)sUnregisterSink };
constexpr int N = sizeof(sealFns) / sizeof(sealFns[0]);
int32_t sealRel[N];   // the relative form: distances from the start of this table (filled once, both lie in this file)
bool sealTableReady() {
  if (!kRelative) return true;
  for (int i = 0; i < N; i++) {
    intptr_t d = (intptr_t)sealFns[i] - (intptr_t)sealRel;
    if (d != (intptr_t)(int32_t)d) return false;
    sealRel[i] = (int32_t)d;
  }
  return true;
}
const void* sealTable() { return kRelative ? (const void*)sealRel : (const void*)sealFns; }

}  // namespace

extern "C" {
__attribute__((visibility("default"))) jint JNI_OnLoad(JavaVM* v, void*) {
  vm = v;
  pthread_key_create(&attached, [](void*) { vm->DetachCurrentThread(); });
  JNIEnv* e = nullptr;
  if (v->GetEnv((void**)&e, JNI_VERSION_1_6) != JNI_OK || !sealTableReady()) return JNI_ERR;
  jclass c = e->FindClass("com/olexweb/meet/app/call/Seal");
  if (!c) return JNI_ERR;
  runId = e->GetMethodID(c, "run", "([B)[B");
  return JNI_VERSION_1_6;
}
__attribute__((visibility("default"))) jlong Java_com_olexweb_meet_app_call_Seal_make(JNIEnv* e, jobject self) {
  Seal* s = new Seal();
  s->table = sealTable();
  s->owner = e->NewGlobalRef(self);
  return (jlong)(intptr_t)s;
}
__attribute__((visibility("default"))) void Java_com_olexweb_meet_app_call_Seal_free(JNIEnv*, jobject, jlong p) {
  Seal* s = (Seal*)(intptr_t)p; if (s) sRelease(s);
}
}
