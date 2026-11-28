#include "stsv_audio_diag.h"

#include <assert.h>
#include <stdio.h>

int main(void) {
    stsv_audio_tracker tracker = {0};

    assert(stsv_audio_tracker_add(&tracker, 10, 1024));
    assert(stsv_audio_tracker_add(&tracker, 11, 2048));
    assert(tracker.live_count == 2);
    assert(tracker.live_bytes == 3072);
    assert(tracker.peak_bytes == 3072);
    assert(tracker.total_loaded == 2);

    assert(!stsv_audio_tracker_add(&tracker, 10, 4096));
    assert(tracker.duplicate_adds == 1);
    assert(tracker.live_count == 2);
    assert(tracker.live_bytes == 3072);

    assert(stsv_audio_tracker_remove(&tracker, 10));
    assert(tracker.live_count == 1);
    assert(tracker.live_bytes == 2048);
    assert(tracker.total_freed == 1);
    assert(!stsv_audio_tracker_remove(&tracker, 99));
    assert(tracker.unmatched_frees == 1);
    assert(!stsv_audio_tracker_add(&tracker, 12, 0));
    assert(tracker.untracked == 1);

    assert(stsv_audio_tracker_remove(&tracker, 11));
    for (uint32_t i = 1; i <= STSV_AUDIO_TRACK_MAX; i++) {
        assert(stsv_audio_tracker_add(&tracker, 1000 + i, 8));
    }
    assert(tracker.live_count == STSV_AUDIO_TRACK_MAX);
    assert(!stsv_audio_tracker_add(&tracker, 999999, 8));
    assert(tracker.untracked == 2);

    for (uint32_t i = 1; i <= STSV_AUDIO_TRACK_MAX; i++) {
        assert(stsv_audio_tracker_remove(&tracker, 1000 + i));
    }
    assert(tracker.live_count == 0);
    assert(tracker.live_bytes == 0);
    assert(tracker.total_loaded == STSV_AUDIO_TRACK_MAX + 2);
    assert(tracker.total_freed == STSV_AUDIO_TRACK_MAX + 2);
    assert(tracker.peak_bytes == (uint64_t) STSV_AUDIO_TRACK_MAX * 8);

    stsv_music_tracker music = {0};
    assert(stsv_music_tracker_add(&music, (uintptr_t) 0x1001));
    assert(stsv_music_tracker_add(&music, (uintptr_t) 0x1002));
    assert(music.live_count == 2);
    assert(music.peak_live == 2);
    assert(music.total_opened == 2);
    assert(!stsv_music_tracker_add(&music, (uintptr_t) 0x1001));
    assert(music.duplicate_adds == 1);
    assert(stsv_music_tracker_remove(&music, (uintptr_t) 0x1001));
    assert(music.live_count == 1);
    assert(music.total_freed == 1);
    assert(!stsv_music_tracker_remove(&music, (uintptr_t) 0x9999));
    assert(music.unmatched_frees == 1);
    assert(stsv_music_tracker_remove(&music, (uintptr_t) 0x1002));
    assert(music.live_count == 0);
    assert(music.total_freed == 2);

    puts("audio_diag_test: PASS");
    return 0;
}
