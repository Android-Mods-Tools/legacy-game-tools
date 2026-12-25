#pragma once

#include <atomic>
#include <mutex>
#include <string_view>

namespace legacy {
class UnityLoad {
 public:
  // 対象がまだ見えなければ次のロード通知を待ち、成功・失敗の確定後は一度だけ通知する。
  template <class Inspect, class Notify>
  void handle(const char *name, Inspect inspect, Notify notify) {
    if (finished.load() || !name || !std::string_view(name).ends_with("libunity.so")) return;
    {
      std::lock_guard lock(mutex);
      if (finished.load() || !inspect()) return;
      finished.store(true);
    }
    notify();
  }

 private:
  std::atomic<bool> finished{false};
  std::mutex mutex;
};
} // 名前空間 legacy
