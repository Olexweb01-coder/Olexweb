// Stands in for the call library's side (webrtc api/frame_transformer_interface.h, api/ref_count.h): real C++ classes
// and real virtual calls, built the way the phone's library is (relative tables on 64-bit ARM when RELATIVE is set).
#include <cstdint>
#include <cstddef>
#include <cstring>
#include <memory>
#include <atomic>
#include <cstdio>
namespace webrtc {
enum class RefCountReleaseStatus { kDroppedLastRef, kOtherRefsRemained };
class RefCountInterface { public: virtual void AddRef() const = 0; virtual RefCountReleaseStatus Release() const = 0; protected: virtual ~RefCountInterface() = default; };
template <class T> class scoped_refptr { public: scoped_refptr() : p_(nullptr) {} scoped_refptr(T* p) : p_(p) { if (p_) p_->AddRef(); } scoped_refptr(const scoped_refptr& o) : p_(o.p_) { if (p_) p_->AddRef(); }
  ~scoped_refptr() { if (p_) p_->Release(); } T* get() const { return p_; } T* operator->() const { return p_; } private: T* p_; };
struct View { const uint8_t* data_; size_t size_; };
class TransformableFrameInterface { public: virtual ~TransformableFrameInterface() = default;
  virtual View GetData() const = 0; virtual void SetData(View data) = 0; virtual uint8_t GetPayloadType() const = 0; virtual bool CanSetPayloadType() const { return false; }
  virtual void SetPayloadType(uint8_t) {} virtual uint32_t GetSsrc() const = 0; virtual uint32_t GetTimestamp() const = 0; };
class TransformedFrameCallback : public RefCountInterface { public: virtual void OnTransformedFrame(std::unique_ptr<TransformableFrameInterface> frame) = 0; virtual void StartShortCircuiting() {} };
class FrameTransformerInterface : public RefCountInterface { public:
  virtual void Transform(std::unique_ptr<TransformableFrameInterface> frame) = 0;
  virtual void RegisterTransformedFrameCallback(scoped_refptr<TransformedFrameCallback>) {}
  virtual void RegisterTransformedFrameSinkCallback(scoped_refptr<TransformedFrameCallback>, uint32_t ssrc) {}
  virtual void UnregisterTransformedFrameCallback() {}
  virtual void UnregisterTransformedFrameSinkCallback(uint32_t ssrc) {} };
}
using namespace webrtc;
static std::atomic<int> framesAlive{0}, cbRefs{0};
class Frame : public TransformableFrameInterface { public:
  uint8_t buf[64]; size_t n; uint32_t ssrc;
  Frame(uint32_t s, int i) : n(32), ssrc(s) { framesAlive++; for (size_t k = 0; k < n; k++) buf[k] = (uint8_t)(i + k); }
  ~Frame() override { framesAlive--; }
  View GetData() const override { return View{buf, n}; }
  void SetData(View d) override { n = d.size_; memcpy(buf, d.data_, n); }
  uint8_t GetPayloadType() const override { return 96; } uint32_t GetSsrc() const override { return ssrc; } uint32_t GetTimestamp() const override { return 0; } };
class Cb : public TransformedFrameCallback { public:
  mutable std::atomic<int> refs{0}; int got = 0, ok = 0;
  void AddRef() const override { refs++; cbRefs++; }
  RefCountReleaseStatus Release() const override { cbRefs--; return --refs == 0 ? RefCountReleaseStatus::kDroppedLastRef : RefCountReleaseStatus::kOtherRefsRemained; }
  void OnTransformedFrame(std::unique_ptr<TransformableFrameInterface> f) override { got++; View v = f->GetData(); bool good = v.size_ == 32; for (size_t k = 0; k < v.size_ && good; k++) good = v.data_[k] == (uint8_t)(((got - 1) + k) ^ 0x5a); if (good) ok++; } };
// what RtpSender/RtpReceiver do with a transformer: hold it, hand it a callback, pass frames, let go
extern "C" int drive(void* p, int frames) {
  auto* t = reinterpret_cast<FrameTransformerInterface*>(p);
  Cb cb; cb.AddRef();
  { scoped_refptr<FrameTransformerInterface> hold(t);                           // AddRef (where 1.0.18 crashed on arm64)
    hold->RegisterTransformedFrameCallback(scoped_refptr<TransformedFrameCallback>(&cb));
    for (int i = 0; i < frames; i++) hold->Transform(std::make_unique<Frame>(1234u, i));
    hold->RegisterTransformedFrameSinkCallback(scoped_refptr<TransformedFrameCallback>(&cb), 99u);
    hold->UnregisterTransformedFrameSinkCallback(99u);
    hold->UnregisterTransformedFrameCallback(); }
  printf("frames sent %d, came back %d, sealed right %d, frames left over %d, callback holds left %d\n", frames, cb.got, cb.ok, framesAlive.load(), cbRefs.load() - 1);
  return cb.got == frames && cb.ok == frames && framesAlive.load() == 0 && cbRefs.load() == 1 ? 0 : 1;
}
