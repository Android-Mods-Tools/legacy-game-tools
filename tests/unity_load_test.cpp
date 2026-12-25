#include "../app/src/main/cpp/UnityLoad.h"
#include <cassert>

int main() {
  legacy::UnityLoad load;
  bool visible = false;
  int inspections = 0, notifications = 0;
  const auto inspect = [&] {
    ++inspections;
    return visible;
  };
  const auto notify = [&] {
    ++notifications;
    // 通知中に別のロード通知が来ても二重に報告しない。
    load.handle("libunity.so", inspect, [] { assert(false); });
  };
  load.handle("libother.so", inspect, notify);
  assert(inspections == 0);
  load.handle("libunity.so", inspect, notify);
  assert(inspections == 1 && notifications == 0);
  visible = true;
  load.handle("/lib/libunity.so", inspect, notify);
  load.handle("/lib/libunity.so", inspect, notify);
  assert(inspections == 2 && notifications == 1);
}
