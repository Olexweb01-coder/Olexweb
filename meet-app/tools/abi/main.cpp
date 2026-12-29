// A small Java machine for seal.cpp (only what it uses), then the library's side drives the hook.
#include <jni.h>
#include <cstdio>
#include <cstdlib>
#include <cstring>
extern "C" jint JNI_OnLoad(JavaVM*, void*);
extern "C" jlong Java_com_olexweb_meet_app_call_Seal_make(JNIEnv*, jobject);
extern "C" void Java_com_olexweb_meet_app_call_Seal_free(JNIEnv*, jobject, jlong);
extern "C" int drive(void*, int);
struct Arr { jsize n; jbyte* d; };
static JNIEnv env; static JNINativeInterface fns; static JavaVM vm; static JNIInvokeInterface vfns;
static jint GetEnv(JavaVM*, void** e, jint) { *e = &env; return JNI_OK; }
static jint Attach(JavaVM*, JNIEnv** e, void*) { *e = &env; return JNI_OK; }
static jint Detach(JavaVM*) { return JNI_OK; }
static jclass FindClass(JNIEnv*, const char*) { return (jclass)1; }
static jmethodID GetMethodID(JNIEnv*, jclass, const char*, const char*) { return (jmethodID)1; }
static jobject NewGlobalRef(JNIEnv*, jobject o) { return o; }
static void DeleteGlobalRef(JNIEnv*, jobject) {}
static void DeleteLocalRef(JNIEnv*, jobject o) { if (o && o != (jobject)7) { Arr* a = (Arr*)o; free(a->d); delete a; } }
static jboolean ExceptionCheck(JNIEnv*) { return JNI_FALSE; }
static void ExceptionClear(JNIEnv*) {}
static jbyteArray NewByteArray(JNIEnv*, jsize n) { Arr* a = new Arr{n, (jbyte*)malloc(n)}; return (jbyteArray)a; }
static void SetByteArrayRegion(JNIEnv*, jbyteArray x, jsize s, jsize n, const jbyte* b) { memcpy(((Arr*)x)->d + s, b, n); }
static jsize GetArrayLength(JNIEnv*, jarray x) { return ((Arr*)x)->n; }
static jbyte* GetByteArrayElements(JNIEnv*, jbyteArray x, jboolean*) { return ((Arr*)x)->d; }
static void ReleaseByteArrayElements(JNIEnv*, jbyteArray, jbyte*, jint) {}
// Seal.run(): here "sealing" = every byte xor 0x5a, so the library side can tell the frame went through it
static jobject CallObjectMethodV(JNIEnv*, jobject, jmethodID, va_list ap) { Arr* in = (Arr*)va_arg(ap, jbyteArray); Arr* o = new Arr{in->n, (jbyte*)malloc(in->n)}; for (int i = 0; i < in->n; i++) o->d[i] = in->d[i] ^ 0x5a; return (jobject)o; }
static jobject CallObjectMethod(JNIEnv* e, jobject s, jmethodID m, ...) { va_list ap; va_start(ap, m); jobject r = CallObjectMethodV(e, s, m, ap); va_end(ap); return r; }
int main() {
  fns.FindClass = FindClass; fns.GetMethodID = GetMethodID; fns.NewGlobalRef = NewGlobalRef; fns.DeleteGlobalRef = DeleteGlobalRef; fns.DeleteLocalRef = DeleteLocalRef;
  fns.ExceptionCheck = ExceptionCheck; fns.ExceptionClear = ExceptionClear; fns.NewByteArray = NewByteArray; fns.SetByteArrayRegion = SetByteArrayRegion; fns.GetArrayLength = GetArrayLength;
  fns.GetByteArrayElements = GetByteArrayElements; fns.ReleaseByteArrayElements = ReleaseByteArrayElements; fns.CallObjectMethod = CallObjectMethod; fns.CallObjectMethodV = CallObjectMethodV;
  env.functions = &fns; vfns.GetEnv = GetEnv; vfns.AttachCurrentThread = Attach; vfns.DetachCurrentThread = Detach; vm.functions = &vfns;
  if (JNI_OnLoad(&vm, nullptr) != JNI_VERSION_1_6) { puts("JNI_OnLoad failed"); return 2; }
  jlong t = Java_com_olexweb_meet_app_call_Seal_make(&env, (jobject)7);
  int r = drive((void*)(intptr_t)t, 50);
  Java_com_olexweb_meet_app_call_Seal_free(&env, nullptr, t);
  puts(r == 0 ? "PASS" : "FAIL"); return r;
}
// a program built in one piece has no libraries to look up: frames come the slot way, as NDK's C++ library passes them
#include <dlfcn.h>
extern "C" int dladdr(const void*, Dl_info*) { return 0; }
