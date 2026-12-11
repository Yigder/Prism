// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include <atomic>
#include <algorithm>
#include <cstdint>
#include <cstring>
#include <vector>
// Exactly one producer and one consumer. Capacity is fixed at construction.
class PcmRing {
    const uint64_t capacity;
    std::vector<float> data;
    alignas(64) std::atomic<uint64_t> readAt{0};
    alignas(64) std::atomic<uint64_t> writeAt{0};
public:
    explicit PcmRing(uint64_t frames):capacity(frames),data(frames*2) {}
    uint64_t queued() const { const auto r=readAt.load(std::memory_order_acquire); return writeAt.load(std::memory_order_acquire)-r; }
    uint64_t consumed() const { return readAt.load(std::memory_order_acquire); }
    uint64_t write(const float* src,uint64_t frames) {
        const auto w=writeAt.load(std::memory_order_relaxed), r=readAt.load(std::memory_order_acquire);
        const auto n=std::min(frames,capacity-(w-r)), first=std::min(n,capacity-w%capacity);
        std::memcpy(data.data()+2*(w%capacity),src,first*2*sizeof(float));
        std::memcpy(data.data(),src+first*2,(n-first)*2*sizeof(float));
        writeAt.store(w+n,std::memory_order_release); return n;
    }
    uint64_t read(float* dst,uint64_t frames) {
        const auto r=readAt.load(std::memory_order_relaxed),w=writeAt.load(std::memory_order_acquire);
        const auto n=std::min(frames,w-r), first=std::min(n,capacity-r%capacity);
        std::memcpy(dst,data.data()+2*(r%capacity),first*2*sizeof(float));
        std::memcpy(dst+first*2,data.data(),(n-first)*2*sizeof(float));
        std::fill(dst+n*2,dst+frames*2,0.0f);
        readAt.store(r+n,std::memory_order_release); return n;
    }
};
