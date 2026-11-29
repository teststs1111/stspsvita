#ifndef STSV_MEMORY_CONFIG_H
#define STSV_MEMORY_CONFIG_H

/*
 * vitaGL's legacy_pool_size is only the GL1 immediate-mode vertex scratch
 * buffer; scene_reset() obtains it through gpu_alloc_mapped_temp().
 *
 * stsvita(4).log recorded a 384-byte high-water across 95,432 valid frames,
 * with zero overrun frames. A 1 MiB pool preserves more than 2,700x that
 * observed usage while reducing each scene-reset reservation from 8 MiB.
 *
 * Keep a 1,024x floor as a regression guard. If a later Vita log reports a
 * larger high-water, update the observed value and reassess this budget.
 */
#define STSV_LEGACY_POOL_SIZE_BYTES (1u << 20)
#define STSV_LEGACY_POOL_OBSERVED_PEAK_BYTES 384u
#define STSV_LEGACY_POOL_HEADROOM_MULTIPLIER 1024u

#if STSV_LEGACY_POOL_SIZE_BYTES < (STSV_LEGACY_POOL_OBSERVED_PEAK_BYTES * STSV_LEGACY_POOL_HEADROOM_MULTIPLIER)
#error "legacy pool size is below the measured-use safety margin"
#endif

#endif
