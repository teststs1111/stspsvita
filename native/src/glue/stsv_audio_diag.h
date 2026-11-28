#ifndef STSV_AUDIO_DIAG_H
#define STSV_AUDIO_DIAG_H

#include <stdint.h>

#define STSV_AUDIO_TRACK_MAX 512

typedef struct {
    uint32_t id;
    uint32_t bytes;
} stsv_audio_track_entry;

typedef struct {
    stsv_audio_track_entry entries[STSV_AUDIO_TRACK_MAX];
    uint32_t live_count;
    uint32_t total_loaded;
    uint32_t total_freed;
    uint32_t untracked;
    uint32_t duplicate_adds;
    uint32_t unmatched_frees;
    uint64_t live_bytes;
    uint64_t peak_bytes;
} stsv_audio_tracker;

/* Fixed-capacity bookkeeping only: no allocation, locks, or OpenAL calls. */
static inline int stsv_audio_tracker_add(stsv_audio_tracker *tracker,
                                         uint32_t id, uint32_t bytes) {
    if (tracker == 0) return 0;
    if (id == 0 || bytes == 0) {
        tracker->untracked++;
        return 0;
    }
    for (uint32_t i = 0; i < STSV_AUDIO_TRACK_MAX; i++) {
        if (tracker->entries[i].id == id) {
            tracker->duplicate_adds++;
            return 0;
        }
    }
    for (uint32_t i = 0; i < STSV_AUDIO_TRACK_MAX; i++) {
        if (tracker->entries[i].id == 0) {
            tracker->entries[i].id = id;
            tracker->entries[i].bytes = bytes;
            tracker->live_count++;
            tracker->total_loaded++;
            tracker->live_bytes += bytes;
            if (tracker->live_bytes > tracker->peak_bytes) {
                tracker->peak_bytes = tracker->live_bytes;
            }
            return 1;
        }
    }
    tracker->untracked++;
    return 0;
}

static inline int stsv_audio_tracker_remove(stsv_audio_tracker *tracker,
                                            uint32_t id) {
    if (tracker == 0 || id == 0) return 0;
    for (uint32_t i = 0; i < STSV_AUDIO_TRACK_MAX; i++) {
        if (tracker->entries[i].id == id) {
            uint32_t bytes = tracker->entries[i].bytes;
            tracker->entries[i].id = 0;
            tracker->entries[i].bytes = 0;
            if (tracker->live_count > 0) tracker->live_count--;
            tracker->live_bytes = tracker->live_bytes >= bytes
                    ? tracker->live_bytes - bytes : 0;
            tracker->total_freed++;
            return 1;
        }
    }
    tracker->unmatched_frees++;
    return 0;
}


#define STSV_MUSIC_TRACK_MAX 32

typedef struct {
    uintptr_t ids[STSV_MUSIC_TRACK_MAX];
    uint32_t live_count;
    uint32_t total_opened;
    uint32_t total_freed;
    uint32_t peak_live;
    uint32_t untracked;
    uint32_t duplicate_adds;
    uint32_t unmatched_frees;
} stsv_music_tracker;

static inline int stsv_music_tracker_add(stsv_music_tracker *tracker,
                                         uintptr_t id) {
    if (tracker == 0 || id == 0) return 0;
    for (uint32_t i = 0; i < STSV_MUSIC_TRACK_MAX; i++) {
        if (tracker->ids[i] == id) {
            tracker->duplicate_adds++;
            return 0;
        }
    }
    for (uint32_t i = 0; i < STSV_MUSIC_TRACK_MAX; i++) {
        if (tracker->ids[i] == 0) {
            tracker->ids[i] = id;
            tracker->live_count++;
            tracker->total_opened++;
            if (tracker->live_count > tracker->peak_live) {
                tracker->peak_live = tracker->live_count;
            }
            return 1;
        }
    }
    tracker->untracked++;
    return 0;
}

static inline int stsv_music_tracker_remove(stsv_music_tracker *tracker,
                                            uintptr_t id) {
    if (tracker == 0 || id == 0) return 0;
    for (uint32_t i = 0; i < STSV_MUSIC_TRACK_MAX; i++) {
        if (tracker->ids[i] == id) {
            tracker->ids[i] = 0;
            if (tracker->live_count > 0) tracker->live_count--;
            tracker->total_freed++;
            return 1;
        }
    }
    tracker->unmatched_frees++;
    return 0;
}

#endif
