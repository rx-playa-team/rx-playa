// JNI bridge for the Automix loop mix renderer (native/loopmix/). Every call
// but render() is made while the mix is being set up; render() runs on the
// player's playback thread, inside its audio sink.
//
// Copyright (C) 2026 Kushagra Singh. GPL-3.0-or-later, with the rest of Playa.
#include <jni.h>

#include <algorithm>
#include <atomic>
#include <cstdint>
#include <memory>
#include <mutex>
#include <unordered_map>
#include <vector>

#include "loopmix/loop_mix_renderer.h"

using playa::loopmix::Deck;
using playa::loopmix::Envelope;
using playa::loopmix::Renderer;

namespace {

std::mutex gHandlesMutex;
std::unordered_map<jlong, std::shared_ptr<Renderer>> gHandles;
std::atomic<jlong> gNextHandle{1};

std::shared_ptr<Renderer> Lookup(jlong handle) {
  if (handle == 0) return nullptr;
  std::lock_guard<std::mutex> lock(gHandlesMutex);
  auto it = gHandles.find(handle);
  return it != gHandles.end() ? it->second : nullptr;
}

Deck* DeckOf(const std::shared_ptr<Renderer>& renderer, jint index) {
  if (!renderer || index < 0 || index > 1) return nullptr;
  return &renderer->deck(index);
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_rentalx_playa_playback_loopmix_LoopMixRenderer_nativeCreate(JNIEnv*, jclass, jint sampleRate) {
  if (sampleRate <= 0) return 0;
  std::shared_ptr<Renderer> renderer;
  try {
    renderer = std::make_shared<Renderer>(sampleRate);
  } catch (...) {
    return 0;
  }
  const jlong handle = gNextHandle.fetch_add(1, std::memory_order_relaxed);
  std::lock_guard<std::mutex> lock(gHandlesMutex);
  gHandles.emplace(handle, std::move(renderer));
  return handle;
}

JNIEXPORT void JNICALL
Java_com_rentalx_playa_playback_loopmix_LoopMixRenderer_nativeDestroy(JNIEnv*, jclass, jlong handle) {
  if (handle == 0) return;
  std::shared_ptr<Renderer> renderer;
  {
    std::lock_guard<std::mutex> lock(gHandlesMutex);
    auto it = gHandles.find(handle);
    if (it == gHandles.end()) return;
    renderer = std::move(it->second);
    gHandles.erase(it);
  }
}

JNIEXPORT void JNICALL
Java_com_rentalx_playa_playback_loopmix_LoopMixRenderer_nativeSetDeck(
    JNIEnv* env, jclass, jlong handle, jint index, jfloatArray left, jfloatArray right,
    jdouble regionStart, jlong loopStart, jlong loopEnd, jdouble releaseAt,
    jdoubleArray knotFrames, jdoubleArray knotPositions, jboolean runOn, jdouble stopAt,
    jdouble preroll, jfloat level) {
  try {
  auto renderer = Lookup(handle);
  Deck* deck = DeckOf(renderer, index);
  if (deck == nullptr || left == nullptr || right == nullptr ||
      knotFrames == nullptr || knotPositions == nullptr) {
    return;
  }
  const jsize frames = std::min(env->GetArrayLength(left), env->GetArrayLength(right));
  deck->left.resize(frames);
  deck->right.resize(frames);
  if (frames > 0) {
    env->GetFloatArrayRegion(left, 0, frames, deck->left.data());
    env->GetFloatArrayRegion(right, 0, frames, deck->right.data());
  }
  deck->regionStart = regionStart;
  deck->loopStart = loopStart;
  deck->loopEnd = loopEnd;
  deck->releaseAt = releaseAt;
  const jsize knots = std::min(env->GetArrayLength(knotFrames), env->GetArrayLength(knotPositions));
  deck->knotTimes.resize(knots);
  deck->knotPositions.resize(knots);
  if (knots > 0) {
    env->GetDoubleArrayRegion(knotFrames, 0, knots, deck->knotTimes.data());
    env->GetDoubleArrayRegion(knotPositions, 0, knots, deck->knotPositions.data());
  }
  deck->runOn = runOn;
  deck->stopAt = stopAt;
  deck->preroll = preroll;
  deck->level = level;
  } catch (...) {
  }
}

JNIEXPORT void JNICALL
Java_com_rentalx_playa_playback_loopmix_LoopMixRenderer_nativeSetEnvelope(
    JNIEnv* env, jclass, jlong handle, jint index, jint kind, jdoubleArray times, jfloatArray values,
    jboolean exponential) {
  try {
  auto renderer = Lookup(handle);
  Deck* deck = DeckOf(renderer, index);
  if (deck == nullptr || times == nullptr || values == nullptr) return;
  Envelope* envelope = kind == 0 ? &deck->gain : kind == 1 ? &deck->lowDb : kind == 2 ? &deck->highPassHz : nullptr;
  if (envelope == nullptr) return;
  const jsize points = std::min(env->GetArrayLength(times), env->GetArrayLength(values));
  envelope->times.resize(points);
  envelope->values.resize(points);
  if (points > 0) {
    env->GetDoubleArrayRegion(times, 0, points, envelope->times.data());
    env->GetFloatArrayRegion(values, 0, points, envelope->values.data());
  }
  envelope->exponential = exponential;
  } catch (...) {
  }
}

JNIEXPORT void JNICALL
Java_com_rentalx_playa_playback_loopmix_LoopMixRenderer_nativePrepare(JNIEnv*, jclass, jlong handle) {
  try { if (auto renderer = Lookup(handle)) renderer->prepare(); } catch (...) {}
}

JNIEXPORT jlong JNICALL
Java_com_rentalx_playa_playback_loopmix_LoopMixRenderer_nativeFirstFrame(JNIEnv*, jclass, jlong handle) {
  try {
  auto renderer = Lookup(handle);
  return renderer ? renderer->firstFrame() : 0;
  } catch (...) { return 0; }
}

JNIEXPORT void JNICALL
Java_com_rentalx_playa_playback_loopmix_LoopMixRenderer_nativeRender(
    JNIEnv* env, jclass, jlong handle, jlong frame, jfloatArray interleaved, jint offsetFrames, jint frames) {
  try {
  if (handle == 0 || interleaved == nullptr || offsetFrames < 0 || frames <= 0) return;
  const jsize totalSamples = env->GetArrayLength(interleaved);
  const int64_t requiredSamples = 2LL * (static_cast<int64_t>(offsetFrames) + static_cast<int64_t>(frames));
  if (requiredSamples > static_cast<int64_t>(totalSamples)) return;
  auto renderer = Lookup(handle);
  if (!renderer) return;

  const size_t sampleCount = static_cast<size_t>(frames) * 2;
  constexpr size_t kStackSamples = 2048;
  float stackBuffer[kStackSamples];
  float* target = stackBuffer;
  thread_local std::vector<float> scratchBuffer;
  if (sampleCount > kStackSamples) {
    if (scratchBuffer.size() < sampleCount) scratchBuffer.resize(sampleCount);
    target = scratchBuffer.data();
  }
  renderer->render(frame, target, frames);
  env->SetFloatArrayRegion(interleaved, static_cast<jsize>(2LL * offsetFrames),
                           static_cast<jsize>(sampleCount), target);
  } catch (...) {
  }
}

JNIEXPORT void JNICALL
Java_com_rentalx_playa_playback_loopmix_LoopMixRenderer_nativeSetFadeOut(JNIEnv*, jclass, jlong handle, jint index,
                                                                        jdouble trackSeconds) {
  try {
  auto renderer = Lookup(handle);
  Deck* deck = DeckOf(renderer, index);
  if (deck == nullptr) return;
  deck->fadeOutAt.store(trackSeconds < 0 ? -1.0
                                         : deck->releasedPositionOf(trackSeconds, renderer->sampleRate()));
  } catch (...) {
  }
}

JNIEXPORT jdouble JNICALL
Java_com_rentalx_playa_playback_loopmix_LoopMixRenderer_nativeHeard(JNIEnv*, jclass, jlong handle, jint index) {
  try {
  auto renderer = Lookup(handle);
  Deck* deck = DeckOf(renderer, index);
  return deck != nullptr ? deck->heard.load() : 0.0;
  } catch (...) { return 0.0; }
}

}  // extern "C"
