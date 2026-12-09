# STS PS Vita handoff

## Current focus (2026-11-16)
User reports that the current Slay the Spire Vita build feels good in brief play. Preserve existing performance and gameplay behavior; current requested fixes are:
1. Disable VSync by default.
2. Fix Japanese language text disappearing due to missing CJK font assets.

## Changes committed on optimization/baseline-profiling
- Commit: `312a9ac9455edf962d21d2257c97a71fa181fe5c`.
- `VitaApplication.Config.vsync` now defaults to false.
- `VitaGraphics.init()` applies the config before the first frame through `VitaNatives.setVsync(config.vsync)`.
- `native/src/glue/gl_glue.c` now calls VitaGL's documented `vglWaitVblankStart(on ? GL_TRUE : GL_FALSE)`; the old local flag was not connected to swap behavior. Keep `vglSwapBuffers(has_commondialog)` argument dedicated to Common Dialog composition; it is not the VSync control.
- Build language defaults are now `eng,jpn` in `build.sh`, `Makefile`, and `pipeline/stsvita_common.py`.
- `pipeline/assets.py` fails clearly if a requested CJK font directory (e.g. `font/jpn`) is absent from the user's source jar instead of silently producing a package without those glyphs.
- README updated to explain Japanese + English fonts are retained by default; other CJK sets can be requested explicitly.
- Cloud Vita build workflow explicitly passes `--langs eng,jpn`.

## Verification
- Host-side checks succeeded on commit `312a9ac9455edf962d21d2257c97a71fa181fe5c`, workflow run `43801654118`.
- VitaSDK/native cloud build succeeded on the same commit, workflow run `43801654160`.
- All cloud build jobs succeeded, including VitaSDK installation, private source-jar retrieval, VPK packaging, and temporary artifact upload.
- Validation reported: `validate: OK (full + slim, 3405 staged assets)`, with build options `--langs eng,jpn` and `--audio-kbps 0`.
- Outputs: full `STSVITA.vpk` (187 MB) and code-only `STSVITA-slim.vpk` (7.5 MB).
- Temporary Actions artifact: `STSVITA-temporary-build`, artifact ID `14197276777`, run `43801654160`; scheduled to expire 2026-11-17 04:14 UTC (2026-11-17 13:14 JST).
- SECURITY: this source repository is public, so its Actions artifacts must be treated as potentially downloadable by anyone with repository read access. Do not share or use this artifact as a private distribution channel. Arrange deletion/expiry and move future VPK delivery to a private, access-controlled destination before handing builds to the user.
- The artifact contains only the two VPKs, not the separate `work/assets_vita/` directory. For device testing, the full `STSVITA.vpk` is self-contained; the slim VPK requires the matching external assets from the exact same build.
- This verifies build/package creation, not Japanese glyph rendering or actual VSync behavior on a physical Vita. Real-device test remains outstanding.

## Next steps
1. Replace the public Actions artifact delivery with a private, access-controlled short-lived delivery channel; do not expose game-derived VPKs through the public repository.
2. After secure delivery, user tests Japanese language selection, VSync-off behavior, and whether the game still feels smooth.
3. If Japanese text still disappears, inspect runtime language-to-font selection, FreeType glyph generation, glyph atlas uploads, and existing `[DIAG font]` logs. Do not assume missing assets are the only possible cause.
4. After this focused test, streamline deployment so asset-only updates can be transferred separately without a full VPK reinstall, while ensuring the asset pack and code package always come from the same clean build.
4. Do not change unrelated performance paths unless measurements show a regression or bottleneck.

## Project policy
- Work exclusively on `optimization/baseline-profiling` in `teststs1111/stspsvita`.
- Never modify main or unrelated repositories.
- Never request, upload, commit, or distribute the user's proprietary `desktop-1.0.jar`, extracted game assets, generated asset trees, or game-derived VPKs outside the private, short-lived build artifact workflow.
- Keep progress and next actions in this file.
- Distinguish host tests, VitaSDK builds, emulator tests, and physical Vita tests; never claim one proves another.

## VSync follow-up (2026-11-16)
- User reports the VSync checkbox remains checked after restart; the on-screen check does not prove the native swap-wait state.
- Root cause candidate: the game's persisted desktop-oriented VSYNC preference can call `Graphics.setVSync(true)` after Vita backend initialization, overriding the backend's false startup config.
- `VitaGraphics.setVSync(boolean)` now deliberately ignores the game's requested value and always calls `VitaNatives.setVsync(false)`. This enforces native VSync OFF even if the game's own checkbox remains checked.
- Commit: `aca14324bd96c3f1defebadc803c094ae7ab75b8`.
- Next: run host CI and a fresh Vita build; physical-device validation is still required to confirm actual frame pacing. UI checkbox state may still reflect the game's persisted preference and is not yet synchronized with the forced native OFF state.


## Stage 2 clear crash report (2026-11-16)
- User reports that immediately after clearing Stage 2, the display went black, audio stopped, and the application returned to the Vita home screen.
- This is consistent with an application abort/uncaught exception rather than a rendering-only hang; root cause is not confirmed.
- Existing runtime patch `tools/vita_patch_runtime.py::patch_float_tostring` documents a previously reproduced TeaVM `Float.toString` buffer overrun that surfaced as `IndexOutOfBounds` in `String.<init>` while Gson serialized a save float during a room transition. It replaces the formatter with `snprintf("%.9g")`. This is a relevant lead because Stage 2 completion may trigger save/transition serialization, but the current report does not prove this is the same fault.
- Native startup redirects stdout/stderr (including TeaVM uncaught-exception traces immediately before `abort()`) to `ux0:data/stsvita/stsvita.log`; the file is truncated at each launch. Critical stderr is unbuffered. The log is the highest-value diagnostic artifact to inspect after reproducing the crash.
- Next investigation: obtain the log from the affected run if still present (do not relaunch first, because startup truncates it); inspect the tail for Java exception/TeaVM abort, native memory/GC diagnostics, and the last game/save transition events. If the log is unavailable, reproduce once and retrieve it before another launch. Keep VSync/FPS and unrelated performance code unchanged until evidence identifies the fault.


## Uploaded stsvita.log analysis (2026-11-16)
- Retrieved user-uploaded `stsvita.log` from conversation Files. The inspected log has 2,093 lines and reaches Act 2 diagnostics after the Act 1 boss victory; the last section contains repeated `[act2-diag] draw-reserve ... invalid=1 ... overflow=1` entries.
- At the same point diagnostics report heap arena free about 1 MB (used 237 MB / arena 238 MB), VRAM 95/96 MB, RAM 70/78 MB, external/newlib use about 240 MB, and `[audio] sound pcm malloc FAILED (7862828 bytes)`. Texture decode also reports `bad png sig` and `[DIAG stb] decode FAILED`.
- This is strong evidence of severe memory/resource exhaustion and/or corrupted/overflowing draw-buffer reservation in Act 2, not merely a settings/save serialization issue. It is consistent with the reported black screen, audio stopping, and return to Vita home. The uploaded log's final entries are repeated invalid draw-reserve diagnostics; no Java exception is established in the available tail.
- Next: inspect the native draw-reserve/circular-buffer guard and texture decode/asset lifetime path around the Act 2 transition. Prioritize preventing invalid index/overflow and bounding retained texture/heap allocations. Do not blindly increase pool sizes: current diagnostics show several pools already near capacity. Keep FPS/VSync changes untouched. Verify with host-side tests and CI; real Vita test required to confirm the Act 2 clear path.


## Stage 2 draw-buffer investigation (2026-11-16)
- Corrected interpretation of the uploaded log: `overflow=1` is not by itself evidence of a corrupted pointer. In upstream vitaGL's `vgl_reserve_data_pool`, each scratch allocation advances the current frame's circular-pool pointer; when it passes the limit, vitaGL falls back to `gpu_alloc_mapped_for_cpu(size)`. The pointer is reset to the start of that display buffer at the end of the frame in `gxm.c`.
- The log's pool #2 base/limit is approximately 10.7 MiB per display buffer (consistent with vitaGL's default 32 MiB total / 3 display buffers). Its pointer had advanced about 14.3 MiB, i.e. roughly 3.6 MiB beyond the limit, so the Act 2 frame had already exceeded its per-frame scratch capacity and was relying on fallback allocations.
- The terminal `size=8388608` reserve is an 8 MiB fallback request. At that time the log shows only ~49 KiB VRAM, ~2.1 MiB RAM, ~7.4 MiB PHYCONT, and ~1.6 MiB newlib free; allocation failure is therefore consistent with overall memory exhaustion. This makes the fallback allocation failure the immediate failure path, while the exact GL buffer operation responsible for the 8 MiB request remains unknown.
- Upstream source references inspected: `Rinnegatamante/vitaGL/source/vgl.c` (`vgl_reserve_data_pool`), `source/gxm.c` (frame-end pool index rotation/reset), `source/buffers.c` (scratch buffer creation/update), and `source/utils/gpu_utils.c` (fallback allocation order). The external source was used to interpret behavior; the exact vitaGL revision bundled in the user's build still needs confirmation from the build workflow.
- Added narrow diagnostics around `glBufferData` and `glBufferSubData` so the next Vita log can attribute large scratch reservations to their originating buffer operation (size, target, usage/offset). Changes: `gl_common_glue.c` and linker wraps in `native/CMakeLists.txt`; commits `6fb81829bc8fded15f418be1cd89e383dcf5d048`, `47f4277cac08a99386186c68ca70f40624e17ed8`, `fc1cad7de79571b65bec04c2486ed55101a5a5b2`.
- Do not increase circular-pool size blindly: doing so reserves more of the same scarce Vita GPU memory that is already nearly exhausted and may displace texture allocations. First identify whether the 8 MiB request comes from dynamic or stream buffers and whether the City frame's unusually high scratch demand is avoidable. Keep VSync/FPS untouched.

- Diagnostic build verification: host-side workflow `43871099781` completed successfully. Vita cloud build `43871099887` is running on commit `d0964ac6d8758e154402506e07bdfbf40779dfdd`; VitaSDK install and private source-JAR retrieval completed, VPK build step is still in progress at handoff update time. The workflow removes prior exposed public VPK artifacts and uploads the generated full VPK to the private `stspsvita-build-private` release only after verification.


## Diagnostic build #14 result (2026-11-16)
- Host-side checks run `43871099781`: success.
- Vita cloud build run `43871099887` / commit `d0964ac6d8758e154402506e07bdfbf40779dfdd`: native/Vita build completed successfully; Japanese font manifest validation also passed (`eng,jpn`, `font/jpn` = 3 files / 49,929,880 bytes, staging assets matched). This confirms the added GL buffer diagnostic wrappers compile into the Vita build.
- Final upload to private release `teststs1111/stspsvita-build-private` failed with HTTP 403 at the step that replaces/uploads `STSVITA.vpk` and `build-manifest.json`. The release metadata GET succeeded, so the likely blocker is that secret `STS_BUILD_TOKEN` lacks Contents: Read and write on the private build repository (or otherwise lacks release-asset write permission). No VPK was delivered; build cleanup ran and removed the game input/generated files. Do not route proprietary build outputs through public releases/artifacts.
- Before rerunning, user needs to update the fine-grained PAT used by public repo secret `STS_BUILD_TOKEN`: repository access must include `teststs1111/stspsvita-build-private`, Repository permissions -> Contents -> Read and write. Then replace the existing secret value in `teststs1111/stspsvita` Settings -> Secrets and variables -> Actions -> `STS_BUILD_TOKEN`. Avoid changing unrelated permissions.
- The diagnostic source changes compile successfully; after the private upload permission is corrected, rerun the build, retrieve the VPK privately, and test Act 2. Do not claim the runtime issue is fixed until the Vita log identifies the originating GL buffer call.

- Follow-up instrumentation refinement: upstream vitaGL `buffers.c` shows `glNamedBufferSubData` can reserve a full `gpu_buf->size` scratch copy even when the requested sub-update is small. Therefore wrappers around `glBufferSubData` alone cannot reveal the true reservation size. Added a direct `__wrap_vgl_reserve_data_pool(uint32_t)` hook that logs the exact reserve size, caller return address, and returned pointer. This should identify the actual 8 MiB request and whether it originates in buffer data/subdata or another vitaGL caller. Commits: `e46b9a2b8edf5b6ad59af8ae6a445bb3c954c24e`, `ac9a510777c480794f757dbf681efe59f1ca428f`.


## VitaSDK build workflow recovery (2026-11-17)
- User asked to continue the private VPK build. The current cloud runner installs VitaSDK 2026.08 from upstream vdpm.
- Build run #17 (43984774866, commit bf318891...) failed during package installation because the upstream all-packages script requested obsolete standalone bzip2; host tests passed.
- A narrow follow-up skipped bzip2, but run #18 (43998384436, commit d1884a362543aaab61fcaa1358fb6a735112404d) then failed on libzip. This confirms that editing the giant upstream install-all list package-by-package is not robust.
- Inspected native/CMakeLists.txt: the project directly links VitaSDK components vitaGL, vitashark, SceShaccCgExt, mathneon, freetype, png16, z, bz2, openal, vorbisfile, vorbis, ogg, and taihen, plus SDK stubs/runtime libraries.
- Replaced upstream ./install-all.sh in .github/workflows/cloud-vita-build.yml with an explicit vdpm install loop for only the direct package targets: vitaGL, vitaShaRK, SceShaccCgExt, libmathneon, freetype, libpng, openal-soft, libvorbis, taihen. This lets vdpm resolve package dependencies while avoiding unrelated legacy package targets such as libzip.
- Commit: 38414c8808ca94b9cc331a2beab6fbcb7396cb77 (ci: install only required VitaSDK packages). Push triggers a new host test and private Vita build. Confirm each requested package target exists in the 2026.08 channel from the next job log; if a direct target name is wrong, correct it based on actual package metadata rather than deleting random packages.
- Run #18 host tests succeeded. Run #18 Vita build failed only at ./install-all.sh with error: target not found: libzip; game JAR download, VPK packaging, and private upload were skipped. Token write permission remains untested by a successful upload.
- Keep proprietary game JAR/assets/VPK private. Do not change main; work only on optimization/baseline-profiling.


## VitaSDK 2026.08 package-name inventory (2026-11-17)
- Run #19 (44001304186, commit 38414c8808ca94b9cc331a2beab6fbcb7396cb77) failed at the first direct package install: `error: target not found: vitaGL`. VitaSDK bootstrap itself succeeded; host tests 44001304177 passed. Proprietary JAR retrieval and VPK generation were skipped. This is a package-name mismatch, not a token/upload failure.
- Do not keep guessing package names or remove more dependencies. The installed vdpm supports `vdpm search TERM`; run #20 is an inventory-only diagnostic that searches the signed 2026.08 channel for `vitagl`, `vitashark`, `shacc`, `mathneon`, `freetype`, `png`, `openal`, `vorbis`, and `taihen`, then intentionally stops before private JAR access. Commit 6f513a82e584d81c09bae73cc3390484405c6081.
- Run #20 Vita build 44001708079 / job 133767127115 was still in host dependency installation at last check; host-side checks 44001708107 passed. Next: poll job steps/logs, extract exact package names from the inventory, then restore the real package install loop and run a full private build. Keep work on optimization/baseline-profiling; no VPK has yet been produced or uploaded.


## VitaSDK package database inspection follow-up (2026-11-17)
- Run #20 (44001708079 / job 133767127115) completed and confirmed VitaSDK 2026.08 bootstrap/install succeeds. The `vdpm search TERM` command produced no visible package results for all test terms; the step was intentionally stopped with exit 42 before proprietary JAR retrieval. Host checks 44001708107 passed.
- Inspected upstream vdpm source/docs: supported syntax is indeed `vdpm search TERM`, implemented as pacman `--sync --search`. The package list in upstream `install-packages.sh` includes legacy names, but the current 2026.08 channel may differ. Need inspect the actual sync database using pacman's `--sync --list`, not infer from silent search calls.
- Run #21 started on commit ac5345d4c9701facf8e2cdd482ec5bc54ab2b0fc (Vita run 44002097588 / job 133768425360; host run 44002097454). It prints installed packages and raw pacman sync database listing before an intentional stop. At last check, job was still in host dependency installation; no VPK was generated. Note: the current diagnostic command uses `./vdpm search vita; search_status=$? || true` under `set -e`; if it exits nonzero, it may terminate before the intended stop. Correct this if the job fails at that line.



## VitaSDK package database follow-up (2026-11-17, latest)
- Run #21 (44002097588 / job 133768425360) completed and failed only at the intentional inventory stop; host tests 44002097454 passed.
- The raw package database query returned a noticeably incomplete-looking set of packages: it did not show expected direct dependencies such as `vitaGL`, `vitaShaRK`, `SceShaccCgExt`, `freetype`, `libpng`, `openal-soft`, or `libvorbis`. A case-sensitive `vdpm search vita` is not conclusive because package names such as `vitaGL` contain uppercase letters, but the earlier exact install attempt `vdpm install vitaGL` did fail with `target not found`.
- Official VitaSDK 2026.08 release/catalogue documentation confirms that the channel should contain 134 packages and lists `vitaGL`, `vitaShaRK`, `SceShaccCgExt`, `freetype`, `libpng`, `openal-soft`, `libvorbis`, and `libmathneon`. The migration guide confirms the new client syntax is `vdpm install PACKAGE`; dependency resolution is automatic. Sources checked: https://vitasdk.org/vitasdk-web/channel/2026.08/packages.html and https://vitasdk.org/migration/.
- This changes the diagnosis: do not treat this as simply a renamed package list. There may be a mismatch between the signed channel catalogue and the actual sync database/configuration used by the runner, or a package DB/architecture selection issue. Do not proceed to proprietary JAR retrieval until the exact metadata issue is understood.
- Workflow commit `f1de603fa2a5669813ec68f03cd74d10dcfb8f03` adds a bounded inventory diagnostic: print pacman.conf, filter exact package entries, search with case-sensitive terms, and request exact package metadata. It intentionally stops before proprietary input access. Poll the resulting run, compare the package configuration/database against the official catalogue, then restore the real package installation and build only after direct package resolution is confirmed.
- No VPK has been generated or uploaded. Keep the JAR/assets/VPK private, keep changes on `optimization/baseline-profiling`, and do not touch `main`.


## VitaSDK package snapshot mismatch resolved in workflow (2026-11-17)
- Run #22 (44002558430 / job 133769941821) failed at the intentional inventory stop; host tests run #58 (44002558437) passed.
- Exact log evidence: bootstrap's pacman.conf pointed at `packages-2026.08-snapshot-20261116.70.1`. GitHub Release API confirms this snapshot has only 57 assets and is missing every required package queried (including vitaGL, vitaShaRK, SceShaccCgExt, libmathneon, freetype, libpng, openal-soft, libvorbis, taihen, and libzip). The database search returned only glm among the terms queried.
- The last complete published 2026.08 snapshot `packages-2026.08-snapshot-20261024.61.1` has 139 release assets and includes all queried native packages. This is confirmed from the official GitHub Release API; the official catalogue also lists the same package set.
- Workflow commit `70b07c29fef73c5460787adfb6ba5f9c34b7fbb6` pins only the Vita repo URL in generated pacman.conf to that immutable complete snapshot, refreshes the DB, verifies exact package metadata, then installs the native dependency set. It does not change the toolchain/core ABI and does not access proprietary game input until dependency installation succeeds.
- Next: poll build run triggered by this commit; ensure refresh and package metadata succeed, then inspect dependency install and native compile. Host tests must pass. Private JAR/VPK upload remains gated behind successful install/build/manifest checks.
- No VPK has been generated or uploaded. Keep all work on `optimization/baseline-profiling`; do not touch `main`.


## VitaSDK package DB visibility diagnostic (2026-11-17)
- Run #23 (44003078750 / job 133771686837) failed in the package verification step: after successfully rewriting pacman.conf to the immutable 2026.08 snapshot and refreshing the `x86_64-linux-gnu` and `vita` sync databases, `./vdpm info vitaGL` returned `package 'vitaGL' was not found`. The build never retrieved the private game JAR or created a VPK. Host checks run 61 (44003093206) passed.
- The workflow now adds a bounded diagnostic before package verification: explicitly exports `VDPM_PACMAN_CONF`, prints the exact config, lists sync DB files and filters the pacman repository inventory for all required package names. This is commit 0a7c5b53d59e68850f404d192061a9e46c8e86a8.
- New diagnostic build run #24 is 44004032289 (job 133774850925), currently in progress at last check. Poll logs and inspect whether pacman sync DB actually contains the expected 134-package 2026.08 catalogue. Do not make assumptions about the root cause until that inventory is available.
- Official 2026.08 catalogue/release docs show the immutable snapshot `packages-2026.08-snapshot-20261024.61.1` and list the required packages; see https://vitasdk.org/vitasdk-web/channel/2026.08/packages.html and https://vitasdk.org/vitasdk-web/releases.html.
- Keep the proprietary JAR/assets/VPK private; no JAR retrieval or packaging until dependency resolution is proven. All changes remain on `optimization/baseline-profiling`; do not touch `main`.


## Vita package database content inspection (2026-11-17)
- Run #24 (44004032289 / job 133774850925) failed at VitaSDK package verification. Exact log evidence: config printed the pinned immutable repo URL packages-2026.08-snapshot-20261024.61.1, pacman --sync --refresh reported both databases downloaded, but the resulting local vita.db was only 6,964 bytes and pacman --sync --list returned no package entries. Required package metadata lookup then failed for vitaGL. This is a repository DB content/selection problem, not simply package naming. The official release API reports the pinned snapshot's vita.db asset is 18,185 bytes and includes the expected 134-package catalogue; the asset vitaGL-0.0.0.r1488.g2bdbe89-1-vita.pkg.tar.xz is present (278,360 bytes).
- The workflow was extended to inspect each downloaded DB with file and tar -tf, dump pacman's complete repo list, and request exact vitaGL metadata without failing early. Commit: e1f3b452cf5b5ce3e8acc6bfb4d8aadf2dc22644.
- Next run is triggered by this commit. Poll its Vita build job and inspect archive contents / metadata. The private game JAR is still gated behind successful SDK dependency installation; no VPK exists yet.
- Keep all changes on optimization/baseline-profiling, do not touch main, and keep proprietary game input and outputs private.


## VitaSDK database direct-asset verification (2026-11-17)
- Latest build #25 (44005233304 / job 133778845306) completed failure at VitaSDK install; host checks passed. The downloaded vita.db is a valid gzip/tar archive but only 6,964 bytes and contains a small, mismatched package set (e.g. newer box2d/expat versions), while the official pinned 2026.08 catalogue has 134 packages and includes vitaGL. pacman --sync --list exposed only a small subset; vitaGL lookup failed.
- GitHub Release API for vitasdk/vitasdk-autobuild tag packages-2026.08-snapshot-20261024.61.1 reports the exact vita.db asset size 18,185 bytes and digest sha256:fdc3383892de595ccc2ca55bf93ce54df84af1fa8f3f25c12595ad11d65c0202; release contains 139 assets and the vitaGL package asset is present.
- Likely fault is pacman's repository DB retrieval/cache path returning a different file than the release asset, not absent package publication. Workflow now downloads the immutable vita.db asset directly with curl, verifies exact size and SHA-256, then installs it into pacman's sync DB path before listing/verifying dependencies. This is a guarded diagnostic/fix; if direct download differs, job stops before private JAR retrieval.
- Workflow commit: 1f21cb5231e7d1da2ae9332ab2c6bc6d9f2449a9. Poll the resulting run and inspect direct DB verification plus pacman --sync --list / vdpm info vitaGL. No private JAR retrieval or VPK packaging has occurred yet. Keep all work on optimization/baseline-profiling; no main changes.


## VitaSDK environment propagation and native compile diagnosis (2026-11-17)
- Build #26 (44010087234) passed VitaSDK package installation but failed in the native compile before VPK packaging. The private game JAR was successfully downloaded, extracted (3,412 asset files), and processed; cleanup ran after failure. No VPK was produced and no proprietary files were published.
- Exact compiler failure in `native/src/glue/gl_common_glue.c`: duplicate definitions of `__real_vgl_reserve_data_pool` and `__wrap_vgl_reserve_data_pool` with conflicting return types (`void *` vs `uint8_t *`). The existing first wrapper already logs the reservation size, circular pool state, invalid fallback result, and draw context. The second wrapper had been added later to log caller addresses, causing the conflicting declarations.
- Fixed by removing the duplicate second wrapper and folding `__builtin_return_address(0)` caller attribution plus >=1 MiB reservation logging into the original wrapper. Commit `168187fbdb5a816fdf634b8fe639e66c8fe14223`.
- Removed the duplicate `--wrap=vgl_reserve_data_pool` linker option from `native/CMakeLists.txt`. Commit `c51bf4fcd59e431c512c487c283e31facb70518a`.
- Earlier in this same build iteration, workflow commit `a28c5e4230f1d38982269871d7c557fc47882dc4` exports `VITASDK` and adds its bin directory to `GITHUB_PATH` for subsequent steps. Host-side tests for that commit passed (run 44010706765).
- Latest commits trigger a fresh private Vita build and host checks. Poll the latest run on `optimization/baseline-profiling`; confirm native compilation, VPK generation, Japanese font manifest validation, and private Release upload. If compilation advances, inspect any further linker errors before changing source. No VPK is confirmed yet.
- Keep proprietary JAR/assets/VPK private, do not touch `main`, and do not claim hardware testing.


## Memory investigation continuation (2026-11-19)
- Re-enabled the single existing Slay the Spire Vita automation (daily flexible schedule, target 20:30 Asia/Tokyo) and narrowed its mission to memory ownership, draw-pool attribution, safe reuse/release, and regression-tested fixes. No competing automation was created.
- Diagnostic Vita build run `44410431622` and host test run `44410431775` both completed successfully. Latest `native-callsite-disassembly` artifact: `14478524832`; latest symbol report artifact: `14478779662`.
- Parsed every direct `bl __wrap_vgl_reserve_data_pool` callsite against the current build's symbol table. Calls originate from multiple categories: client-array pointer uploads (`vglVertexPointer`, `vglColorPointer`, `vglTexCoordPointer`, `vglIndexPointer`); custom-shader and fixed-function draw paths (`glDrawArrays`, `glDrawElements`, multidraw variants); matrix uniform uploads; texture allocators (`gpu_alloc_compressed_texture`, compressed/cube variants); plus `glReadPixels`, framebuffer blit, `glEnd`, and `scene_reset`.
- Therefore the 8 MiB reserve failure cannot yet be attributed solely to draw calls: the same circular pool serves both draw/uniform scratch and texture allocation paths. The old logged caller `0x8158dda3` does not match any current-build reserve callsite and still resolves inside a non-call instruction in `cff_parse_vsindex`; likely binary mismatch or pre-entry return-address corruption. The wrapper preserves LR immediately on entry.
- Source review: `VitaApplication` keeps one GL context for the process; `Buffers.clearPins()` clears per-frame client-array pins; audio SFX decode frees its temporary PCM after `alBufferData`, and music disposal frees its OpenAL buffers/OGG handle. These paths are not currently proven leaks.
- A bounded-spill bookkeeping weakness was found for follow-up: `STSV_SPILL_TRACK=128`; `stsv_spill_note()` silently fails when the table is full (or texture id is zero), while `stsv_tex_can_alloc()` has already incremented `stsv_spill_used`. This can strand spill *budget accounting* after texture deletion and prevent later safe spill admissions; it does not itself prove the native allocation leak or explain the 8 MiB draw-reserve failure. Before changing it, add a small isolated test for slot/refund behavior and verify texture-id lifetime assumptions.
- Next decisive evidence is a log from the current diagnostic binary: map the exact caller address and size of the failed 8 MiB reservation. Do not make blind pool-size changes. Continue source-level ownership review and a regression-tested spill-accounting correction if the isolated test confirms it.


## Spill-budget accounting fix (2026-11-19, manual continuation)
- Confirmed a concrete accounting defect in `native/src/glue/gl_common_glue.c`: `stsv_tex_can_alloc()` incremented `stsv_spill_used` before `stsv_spill_note()`, but `stsv_spill_note()` silently did nothing when the bound texture ID was zero or all 128 tracking slots were occupied. Such admitted bytes could never be refunded by `stsv_gl_delete_texture()`, so the bounded spill budget could become permanently consumed even after textures were deleted.
- The previous re-upload path also checked `stsv_spill_used + need` before subtracting the existing entry for the same texture ID. A texture replacement could therefore be refused even when replacing its old spill allocation would fit the budget.
- Added allocation-free helper `native/src/glue/stsv_spill_tracker.h`. Admission now requires a nonzero texture ID and an existing/free tracking slot; replacing an existing ID subtracts its old recorded bytes before budget validation; rejected admissions leave both the table and usage unchanged. Refund clears the matching record and restores its bytes. If all tracking slots are occupied, new untrackable spill requests fail closed rather than silently leaking accounting.
- Wired the helper into `stsv_tex_can_alloc()` and `stsv_spill_refund()`. The existing pool-first behavior, 6 MiB spill budget, 48 MiB malloc reserve, texture formats, and visual/audio quality settings are unchanged. The 128-entry table was not enlarged.
- Added `native/tests/spill_tracker_test.c` and integrated it into `make test`. Cases cover re-upload replacement, projected-budget rejection, ID zero, full-table rejection, updating an existing ID with a full table, refund/slot reuse, and refund of an unknown ID.
- Commits on `optimization/baseline-profiling`: `138c2b07` (helper), `30019dd1` (C regression tests), `d27a73eb` (native integration), `472362ca` (test target), `a99a071f` (formatting), `cc806ab2` (use Make's configured compiler).
- Host CI: workflow run `44447331922` completed successfully on `cc806ab2b2b3f2ebdd9442575062d9caa4a3769d`. The run passed shell syntax/help checks, all 53 Python tests, the Java frame-pacing test, and the added C test (the C test is silent on success and is part of the successful `make test` recipe).
- Earlier host run `44447112041` failed only because the first test recipe used shell parameter expansion for the compiler; changed it to Make's built-in `$(CC)`, then reran the full workflow successfully.
- NOT YET VERIFIED: VitaSDK compile/link and physical Vita behavior. No VPK was built or installed in this continuation. This accounting fix prevents one identified source of artificial spill-budget exhaustion; it does NOT yet prove the original 8 MiB vitaGL draw-reserve failure or Act-transition crash is fixed.
- Next: inspect the latest vitaGL source/revision and memory ownership around compressed texture upload/delete, then attribute the 8 MiB reservation to an exact callsite. Before any real-device test, produce a VitaSDK build of this branch and only ask the user to test when that is the sole remaining blocker.


## vitaGL reserve-path source attribution (2026-11-19, manual continuation)
- Inspected the exact VitaSDK package from successful cloud build `44410431622`: `vitaGL 0.0.0.r1488.g2bdbe89-1`. Upstream source inspected at commit `2bdbe89`, matching the installed package revision.
- Key distinction: `gpu_alloc_mapped_temp(size)` in `source/utils/gpu_utils.h` calls `vgl_reserve_data_pool(size)` whenever circular pools are enabled. It is used for short-lived CPU-mapped staging buffers, not only vertex/index draw copies.
- In `source/vgl.c`, `vgl_reserve_data_pool` advances the current display buffer's circular scratch pointer. Once the per-frame region is exceeded, it falls back to `gpu_alloc_mapped_for_cpu(size)` and marks that fallback allocation dirty for deferred garbage collection. Thus an 8 MiB reserve can be a temporary texture-upload staging buffer; the name “draw reserve” is broader than the actual use.
- `source/utils/gpu_utils.c::gpu_alloc_compressed_texture` calls `gpu_alloc_mapped_temp(image_size)` in its UBC/PVRTC/default swizzle paths before `sceGxmTransferCopy`. The exact build disassembly has direct reserve callsites inside `gpu_alloc_compressed_texture` at call instructions around `0x81543aba`, `0x81543b06`, and `0x81543d3a`, and inside `gpu_alloc_compressed_cube_texture` around `0x81542b86`, `0x81542bd2`, and `0x81542c32`. Those are staging copies, not the permanent texture allocation itself.
- The same reserve pool is also called from client-array uploads, fixed/custom-shader draw paths, matrix-uniform uploads, `glEnd`, and `scene_reset`. Therefore the old 8 MiB failure cannot be assigned to drawing or texture upload without a valid caller address from the same binary.
- A relevant pressure interaction remains to verify: the project's `stsv_tex_can_alloc()` guard checks whether the permanent texture allocation appears admissible, but vitaGL may then allocate an additional `image_size` temporary staging buffer from the per-frame circular pool. The guard does not reserve that staging capacity. This is a plausible way for a texture upload to pass admission and then fail on the temporary reserve, but is not yet proven to be the reported failing call.
- The vitaGL source also contains a full-buffer scratch copy in `glNamedBufferSubData` when a recently used scratch VBO is updated. However, that function is not among the direct reserve callsites in the current `reserve-callers.txt` artifact, so do not prioritize it for this binary without new evidence.
- Artifact `14478524832` was re-downloaded before expiry and inspected in this session. The reserve callsite listing confirms the above function groups; the old logged `0x8158dda3` still does not match a valid call-return site in the current build.
- Next: use a same-build Vita log to map the failing 8 MiB request to one of the exact callsites and record the asset path/texture dimensions or draw count. Until that caller is identified, do not enlarge the circular pool or change texture formats/quality. The spill-tracker bookkeeping fix above is independent and does not itself resolve this reserve failure.


## vitaGL pool admission and temporary upload memory audit (2026-11-19, manual continuation)
- Inspected upstream vitaGL source at the exact installed package revision `2bdbe89` (`vitaGL 0.0.0.r1488.g2bdbe89-1`), including `source/utils/gpu_utils.c`, `source/utils/gpu_utils.h`, `source/utils/mem_utils.c`, and `source/vgl.c`.
- `gpu_alloc_compressed_texture()` allocates the permanent texture backing store with `gpu_alloc_mapped_for_gpu(tex_size)` first. For UBC2/UBC3/UBC5 and some PVRTC/default paths with aligned dimensions within the vitaGL limits, it then allocates a second, temporary CPU-mapped staging buffer of `image_size` via `gpu_alloc_mapped_temp(image_size)` and copies the source into it before `sceGxmTransferCopy`. Both allocations coexist during upload.
- `gpu_alloc_mapped_for_gpu` tries pools in order VRAM → RAM → PHYCONT → BUDGET → external/newlib. `gpu_alloc_mapped_for_cpu` (used by `vgl_reserve_data_pool` overflow) tries RAM → PHYCONT → BUDGET → VRAM → external/newlib. Thus permanent texture data and temporary staging can compete for the same remaining pools; an earlier successful texture-admission check does not reserve either allocation.
- `vglMemFree(type)` is not the largest contiguous free block: `mem_utils.c` reports `tm_free[type]` for the custom heap or `capacity - current_in_use` from mspace statistics. Both are aggregate free-byte counts. The project's `stsv_pool_maxfree()` takes the maximum of VRAM/RAM/PHYCONT and omits BUDGET, while the actual vitaGL allocators can fall through multiple pools and may fail on fragmentation even when aggregate free bytes exceed the request. Treat this guard as a conservative heuristic, not proof that the next allocation will succeed.
- In the UBC staging path, `gpu_alloc_mapped_temp()` returns the circular-pool region or a fallback from `gpu_alloc_mapped_for_cpu()`. The upstream function returns that pointer without a failure-safe caller contract; the UBC path immediately copies into it. A null fallback can therefore become a null-destination copy. This matches the observed failure mode but is not yet tied to the old 8 MiB request: the exact caller address from the old log is still inconsistent with the current build, and some large DXT paths use CPU swizzling instead of the temporary transfer path.
- No runtime code changed in this audit. Do not patch vitaGL allocation order or add a speculative direct-source upload macro until the exact failed callsite, texture format/dimensions, and source-buffer alignment/lifetime are established. A bypass of the staging copy may be unsafe if the source is not suitably aligned or remains live through the transfer.
- Latest branch head at this audit: `c2a2b085a97d617748750141ff756fac24ed1381`. VitaSDK workflow run `44448464630` is in progress on that exact commit; host regression run `44447331922` passed on the spill-tracker fix parent. Poll the VitaSDK run before requesting any device work.
- Next: inspect the exact `vglInitExtended` pool sizes and VitaSDK build result; then, if static source review cannot resolve the failure, use the current-build diagnostic VPK to obtain a same-binary caller address plus the asset/format/dimensions at the first failed large reservation. Only ask for physical-device testing once the build is ready and that log is the sole blocker.


## vitaGL circular scratch pool and deferred GC lifetime (2026-11-19, manual continuation)
- Corrected a potential interpretation trap in the `vglInitExtended(8 * 1024 * 1024, ...)` call: its first `pool_size` parameter is assigned to vitaGL's legacy immediate-mode vertex pool, NOT the circular scratch pool. The circular pool remains `CIRCULAR_POOL_SIZE_DEF = 32 MiB` unless explicitly changed.
- On normal app mode, vitaGL defaults to three display buffers (`gxm_display_buffer_count = 3`). It allocates `circular_data_pool_size / gxm_display_buffer_count` per buffer, so the default scratch capacity is about 10.67 MiB per frame-buffer slot, not 32 MiB per individual frame. A single 8 MiB request can therefore fit only if earlier scratch reservations on that slot have consumed less than about 2.67 MiB.
- At `vglSwapBuffers()` frame end, vitaGL increments the frame counter, rotates `vgl_circular_idx` to `vgl_framecount % gxm_display_buffer_count`, and resets that slot's pointer to its base. The GC then advances its purge ring. `FRAME_PURGE_FREQ` is 4; fallback allocations marked dirty by `vgl_reserve_data_pool()` are freed only when their purge slot is collected, several frame cycles later.
- Consequence: if one frame's uploads/draw scratch exceed the ~10.67 MiB slot, later reservations in that frame fall back to CPU-mapped allocations. Those allocations remain live through the deferred GPU-safe purge window; a burst of large uploads can therefore create a transient multi-frame native-memory peak without a permanent leak. This is a source-backed mechanism consistent with the old exhaustion evidence, but the actual 8 MiB caller still needs a valid same-build address before attributing the reported failure to texture upload versus draw scratch.
- Do not change display-buffer count, circular pool size, or purge frequency without measured evidence: each trades memory capacity against GPU in-flight safety, frame pacing, and total reserved memory.


## Diagnostic VPK build completed (2026-11-19 manual continuation)
- The VitaSDK workflow `44448464630` on commit `c2a2b085a97d617748750141ff756fac24ed1381` completed with conclusion `success`. All build steps succeeded, including VitaSDK install, VPK packaging, symbol/callsite reports, Japanese font payload/manifest verification, private-release upload, and cleanup of temporary game-derived build inputs.
- Host-side checks workflow `44450005277` on documentation-only head `964075a54b95a5c3458a8d7bdb9545d9ab2ff1ff` also completed with conclusion `success`.
- Private release `teststs1111/stspsvita-build-private` tag `temp-build-1` was updated at 2026-11-19 03:41 UTC. Confirmed assets include `STSVITA.vpk` (195,852,744 bytes; asset ID `766092603`), `build-manifest.json` (2,504 bytes; asset ID `766092975`), and `STSVITA.map` (7,858,504 bytes; asset ID `766093047`). Exact VPK release URL: https://github.com/teststs1111/stspsvita-build-private/releases/download/temp-build-1/STSVITA.vpk
- Workflow artifacts (all non-expired at check time): `native-callsite-disassembly` ID `14496760901`, `native-address-symbol-report` ID `14495728749`, and `native-linker-map` ID `14497020826`. Re-inspected the latest callsite disassembly. `__wrap_vgl_reserve_data_pool` saves the incoming LR immediately at function entry (`mov fp, lr`) before diagnostic logging, so this build should provide a reliable caller address for the wrapper's logged large/fallback reservations.
- The VPK was built from `c2a2...` before subsequent documentation-only commits; no runtime source changes were made by those later commits. Host checks pass on the current branch head. No physical-device result is known.
- Static analysis is now at the point where the remaining useful discriminator is a log from this exact diagnostic binary under the failing Act transition / long-session scenario. Do not ask for hardware testing unless this same diagnostic build is actually needed on-device; if it is, clearly label it as diagnostic-only, explain that it is not a fix, and ask the user to return the fresh `stsvita.log` (especially the first large `draw-reserve`/fallback failure and preceding texture/draw context). Avoid claiming a fix or requesting routine reinstallation.


## SFX decode peak-memory reduction (2026-11-19, manual continuation)
- Reviewed the native OGG/WAV loader and Java VitaAudio.newSound() boundary. stsv_sound_load() consumes the supplied byte pointer synchronously: OGG decoding completes and ov_clear() runs before return; WAV upload copies the samples into a temporary native buffer and frees it before return. Neither path stores the caller's encoded-data pointer.
- VitaAudio.newSound() previously copied each FileHandle.readBytes() result into an unsafe buffer, then called Buffers.addr() on that non-array-backed buffer. Buffers.addr() drains it into another Java byte[] and pins that array until end-of-frame. The decode therefore held two redundant copies of the encoded SFX payload (plus the original FileHandle byte[]) at once, with avoidable full-buffer copies and delayed release of the pinned copy.
- Changed the call to nSoundLoad(Address.ofData(ogg), ogg.length) and removed the unsafe-buffer allocation/copy/free imports. The local ogg array remains strongly reachable for the complete synchronous native call. This uses the same TeaVM backing-array address mechanism already used by newMusic() for its synchronous path-open call and documented in Buffers.java. The optimization removes both redundant copies and the frame-pinned duplicate.
- Runtime behavior, decoded PCM allocation, OpenAL buffer ownership, and audio quality are unchanged. This reduces transient memory by the encoded OGG file size, but it does not eliminate the separate decoded PCM allocation (the historical ~7.5 MiB malloc failure remains a symptom of broader memory pressure, not proven to originate in this copy).
- Commit: 8567457a7975c6ea554a6069932e92df27fa9087 (perf(audio): avoid copying encoded SFX before decode). Host CI and VitaSDK build verification are pending; no physical-device validation has been performed.
- Next: confirm host tests and VitaSDK compilation on this commit. Continue tracing long-session native memory ownership; do not claim the Act-transition failure is fixed and do not request a VPK reinstall for this unverified optimization.


## Audio object disposal audit (2026-11-19)
- Followed the Java disposal calls through to native OpenAL ownership. VitaSound.dispose() calls nSoundFree(buffer); stsv_sound_free() stops any source still bound to that buffer, unbinds it, and calls alDeleteBuffers(). VitaMusic.dispose() removes the object from ACTIVE, calls nMusicFree(handle), and clears its handle; stsv_music_free() stops/deletes its source, deletes its four stream buffers, closes the Vorbis decoder, and frees the native stream object.
- No missing native-free path was found in these explicit dispose() implementations. This does not prove the game always invokes dispose() for every asset, so it is not evidence that long-session AL resources cannot accumulate. Do not add duplicate cleanup or force-dispose objects without tracing the game's asset ownership and current playback references.
- The newSound() input-copy reduction is separate from decoded PCM and OpenAL buffer lifetime. The historical PCM allocation failure can still occur under severe heap pressure; the encoded OGG copy removal is a peak-memory reduction, not a full fix.


## Game-side sound ownership boundary and current CI verification (2026-11-19)
- Rechecked the complete Git tree at branch head `5a7ebbd12b5ebb5ef78f7414c24649b863c22e5a`. This repository contains the Vita backend and native glue only; it does not contain the upstream Slay the Spire game source, its AssetManager/SoundCache implementation, or the game JAR. The only Java audio implementation here is `backend/src/main/java/com/stsvita/backend/VitaAudio.java`.
- Therefore the game-side question "does the game dispose every Sound on scene/run reset, or retain it in an asset cache?" cannot be answered from this repository. The native disposal audit proves only what happens after `Sound.dispose()` is called; it does not establish who calls it or when. Do not infer a leak or add global cleanup based on this missing evidence.
- Verified GitHub Actions directly through the repository workflow-runs collection: latest head `5a7ebbd...` has Host-side checks run `44490693740` (run #98), event `push`, conclusion `success`. This corrects earlier handoff wording that CI was still unconfirmed.
- The latest head has no corresponding VitaSDK build run in the recent workflow list. The most recent successful private Vita build is run `44455664046` on commit `d4f7d7ba8dc59a8f78c68cac892dd119f84bd009`; that is not the exact current head. Do not describe the latest SFX change as freshly VitaSDK-built unless a run for `5a7ebbd...` is found.
- Next useful path: if game-side Sound lifecycle must be proven, inspect the exact matching game source/JAR in the private build workflow environment without publishing or copying proprietary contents into this public repository. Otherwise keep the current backend changes and focus on measured native allocation/texture diagnostics. No physical Vita validation has been reported.


## SFX pointer-lifetime clarification and current validation (2026-11-19)
- Added a callsite comment in `VitaAudio.newSound()` documenting the key lifetime contract: `stsv_sound_load()` is synchronous through decode and OpenAL upload, so the Java byte array may be released after the native call returns. This is documentation only; no runtime behavior changed.
- Commit: `9b3d82fddaf71ba1ee1b72b80f9701659a60e152`.
- Host-side checks for this exact commit completed successfully: workflow run `44493342516`; build script syntax, build help, and `make test` all succeeded.
- Private cloud Vita build for this exact commit is running: workflow run `44493342429`. Do not report VitaSDK build success until it completes.
- The game-side Sound/AssetManager lifecycle remains uninspectable in this backend-only repository. Do not add speculative global Sound cleanup or alter asset lifetime.


## SFX optimization VitaSDK build verified (2026-11-19)
- Private cloud Vita build workflow run `44493342429` completed with conclusion `success` for code commit `9b3d82fddaf71ba1ee1b72b80f9701659a60e152` on `optimization/baseline-profiling`.
- All workflow steps succeeded: VitaSDK installation, private JAR retrieval, full/slim VPK build, native address/callsite reports, Japanese font payload and manifest verification, private release upload, and cleanup of temporary game-derived inputs.
- Full VPK: `STSVITA.vpk`, 195,855,501 bytes; SHA-256 `9c8cd84ded4c24a8f272d7de3653a66837364d709d8804e7b6462d77ae3386ed`; private asset ID `767128192`.
- Private release `teststs1111/stspsvita-build-private`, tag `temp-build-1`, was updated 2026-11-19 09:54 UTC. VPK URL: https://github.com/teststs1111/stspsvita-build-private/releases/download/temp-build-1/STSVITA.vpk
- Manifest: asset ID `767128506`, 2,504 bytes, SHA-256 `13a6337615be7a145508c3e9b6aa824e1a21ce8b1b0c348bfed332c351bc6d47`. Build ID `9b3d82fddaf7-bb3245af30c5`; requested languages `eng,jpn`; Japanese font payload 3 files / 49,929,880 bytes; `full_assets_match_staging=True`.
- Native linker map asset ID `767128637`, 7,858,582 bytes. Diagnostic workflow artifacts: `native-callsite-disassembly` ID `14516358380`, `native-address-symbol-report` ID `14516348244`, `native-linker-map` ID `14517700491`. These expire around 2026-11-20 09:54 UTC.
- This confirms VitaSDK compilation/packaging and private artifact upload, not real Vita runtime behavior. No device test has been reported; do not claim the Act-transition memory failure is fixed. No reinstall requested yet.
- Host checks on the same code commit also passed in run `44493342516`. The only code change in `9b3d82f` relative to the earlier audio optimization is a lifetime-contract comment; the earlier SFX encoded-data copy reduction is included in this build.
- Next: continue source-backed native memory diagnosis and preserve the diagnostic artifacts before expiry if useful. Only request the user to install/test when a specific device-side measurement is necessary and the build is the exact required diagnostic/fix build.

## vitaGL failed-reserve purge-list hazard (2026-11-19, automation follow-up)
- Reconfirmed current branch head 34e5f6e5e8564e1bd40663fac79d9b7472c19ffe; the latest runtime-code build remains commit 9b3d82fddaf71ba1ee1b72b80f9701659a60e152 (later commits are documentation-only). Successful VitaSDK run 44493342429 built the exact code and produced diagnostic artifacts 14516358380 (callsite disassembly), 14516348244 (symbol report), and 14517700491 (linker map).
- The build log pins the actual VitaSDK package to vitaGL 0.0.0.r1488.g2bdbe89-1, matching upstream commit 2bdbe895ddc6a7e410a9ea55a8f53d8173c61ad8. The current binary's --wrap=vgl_reserve_data_pool is present in native/CMakeLists.txt:88-99; its wrapper captures __builtin_return_address(0) at native/src/glue/gl_common_glue.c:412-440, and the disassembly saves incoming LR at wrapper entry before any nested calls. The linker map plus disassembly enumerate 87 direct wrapper callsites across vitaGL draw, buffer, uniform, scene-reset, and texture functions.
- The old runtime address 0x8158dda3 is not one of those call-return sites. In the matching disassembly it lands on a compare instruction in FreeType's cff_parse_maxstack, not after a bl to the wrapper; it cannot safely identify the failed reserve caller.
- New secondary failure-path hazard found in the exact upstream source: source/vgl.c:132-144 calls mark_as_dirty(res) unconditionally after an overflow fallback, even when gpu_alloc_mapped_for_cpu(size) returned NULL. source/utils/mem_utils.h:53-62 appends that pointer to the frame purge list; source/gxm.c:279-286 treats the first NULL as the end of the list and breaks. If execution continues and later allocations are marked dirty in that same ring slot, the inserted null can make those later frees unreachable when the slot is collected. This is a source-proven secondary retention hazard, not proof of the reported crash: many reserve callers may dereference/copy through the null result immediately, and no wrapper-side mutation of VitaGL private GC indices is justified without a VitaSDK-tested fix. No runtime code was changed.
- source/utils/gpu_utils.h:49-65 confirms gpu_alloc_mapped_temp() returns the reserve result directly when circular pools are enabled. source/utils/gpu_utils.c::gpu_alloc_compressed_texture() and gpu_alloc_compressed_cube_texture() use it for temporary mapped staging before sceGxmTransferCopy; the current binary has texture-staging call instructions at 0x81543b72, 0x81543bbe, 0x81543df2 and 0x81542c3e, 0x81542c8a, 0x81542cea respectively (Thumb return addresses are each call address + 5). Other direct callsites are in draw/buffer/uniform paths. Therefore an 8 MiB request still cannot be classified as draw scratch versus texture staging without a valid caller from the same binary.
- Existing diagnostic build identity: build ID 9b3d82fddaf7-bb3245af30c5; VPK SHA-256 9c8cd84ded4c24a8f272d7de3653a66837364d709d8804e7b6462d77ae3386ed. This build is already in the private release from the earlier run; this automation did not upload or publish any JAR, assets, or VPK and did not change the release. Do not ask for a new VPK or reinstall.
- Next concrete discriminator: if this exact diagnostic build is already installed, collect ux0:data/stsvita/stsvita.log after the long-session / Act-transition scenario. The useful block is the first [act2-diag] draw-reserve with size=8388608 or invalid=1, plus the immediately preceding [act2-diag] boundary/mem, [DIAG dxt] path/admission, and city-draw context. If the installed build is not this exact build, do not interpret its caller address against this symbol map; no reinstall is requested. Until a same-build caller is available, do not change pool sizes, allocator order, texture formats, or draw behavior.


## Full-run performance log and diagnostic-output reduction (2026-11-20)
- User confirms a complete real-Vita run through the final victory screen, with intermittent visible stutter but no progression blockers. This establishes end-to-end playability for that tested build; it does not establish that frame pacing is acceptable.
- Parsed the newly uploaded `stsvita(1).log` (57,160 lines). It contains 296 frame-pacing windows and 50 explicit hitch records. Normal windows vary substantially (many around 20–30ms); the largest recorded frame stalls include 7,509ms, 6,854ms, 5,032ms, and several 500–1,500ms events. Swap time is generally about 0.1ms, so presentation/swap is not the dominant measured cost.
- The 6.85s hitch includes 2.345s of tracked file reads; another 7.51s hitch includes 3.392s of reads. Other long hitches (e.g. 516ms, 651ms, 656ms, 1,492ms) have little or no tracked I/O and are charged mainly to the game section. The current repository contains backend/native glue, not the upstream game source, so do not attribute those game-side spikes to a specific game subsystem without further evidence.
- The log contains six GC pauses: young 177ms, 161ms, 487ms, and 224ms; full 474ms and 604ms. These are real pause contributors, but the log alone does not identify a safe backend-side GC fix. Existing exact-size file reads and SFX encoded-buffer copy reduction are already present; do not duplicate those optimizations or enlarge caches speculatively.
- Critical diagnostic finding: 55,636 `[act2-diag] draw-reserve` lines, including 55,516 successful 8MiB reservations from the same caller address; zero records have `invalid=1`. The reserve wrapper synchronously writes every successful request >=1MiB to stderr, which is redirected to the device log. This creates substantial diagnostic I/O and can itself worsen frame pacing. Compared the dominant caller address `0x81597e5b` against `STSVITA.reserve-callers.txt` from successful diagnostic build `9b3d82fddaf71ba1ee1b72b80f9701659a60e152`; it is not present among that binary's wrapped-reserve callsites. Treat this user log as a different/older binary until its exact build identity is established; do not resolve this address against the newer map or infer a source callsite.
- Added a bounded logger in `native/src/glue/gl_common_glue.c`: for each (caller,size) pair, retain the first four large successful reservations and then one sample per 1,024 repeats; retain all invalid results and the active first-24 City draw trace. The helper uses a fixed 128-entry static table and no dynamic allocation. This changes diagnostic verbosity only, not allocation, rendering, gameplay, or memory-pool behavior.
- Commit: `959f398141030c45ac13f619a644b80e41b308a9` (`perf(diag): rate-limit repeated large reserve logs`) on `optimization/baseline-profiling`; `main` remains untouched.
- Host-side CI run `44637871277` completed successfully. Private VitaSDK build run `44637871150` was started for the same commit and was still in progress at this handoff update; confirm its final conclusion before calling the change Vita-build verified.
- Next: confirm VitaSDK build success. Then the next real-device check, if needed, should use the newly built VPK only to compare stutter/log volume; no reinstall or test is requested until the build is confirmed and a new test would materially validate the rate-limited diagnostics. Continue to separate file-read hitches, game-side CPU spikes, and GC pauses; avoid speculative allocator/cache changes.


## Settings persistence / runtime behavior follow-up (2026-11-20)
- User reports that the in-game Settings values for maximum frame rate and VSync still do not persist after changing them. They cannot tell whether the runtime behavior changes internally.
- Confirmed backend behavior: `VitaGraphics.setVSync(boolean)` deliberately ignores its argument and always calls `VitaNatives.setVsync(false)`. This was introduced in commit `aca14324bd96c3f1defebadc803c094ae7ab75b8` to force VSync off after StS restores its saved desktop preference. Therefore the settings checkbox/value can diverge from the actual native swap-wait state; VSync is currently hard-forced OFF regardless of the UI value.
- `VitaApplication.Config.vsync` also defaults false and is applied at startup. Native `stsv_set_vsync(on)` calls `vglWaitVblankStart(on ? GL_TRUE : GL_FALSE)`.
- The Vita backend render loop currently has no explicit maximum-FPS limiter; it continuously calls listener.render() and swaps. The current checked-in backend does not expose an implementation for a user-selected FPS cap. Do not claim that the game's max-FPS value is persisted or applied based only on the UI.
- Important distinction: user says both settings are not saved; this has not yet been proven to be a save-file write failure. For VSync, the known forced-OFF override explains runtime/UI mismatch, but not necessarily persistence of the checkbox. Maximum FPS requires tracing the game's settings serialization and the game's frame-cap call path from the exact supported `desktop-1.0.jar` used in the private build. The game source is not checked into this repository.
- Next investigation: inspect the game's settings serialization/load/save code and call sites in the exact private input JAR/build output; determine whether values are written to `ux0:data/stsvita/preferences/` and reloaded, and whether maximum FPS maps to any Vita backend pacing API. Then make a targeted fix that keeps the displayed setting, persisted value, and runtime behavior consistent. Avoid silently forcing or discarding UI selections. Add host tests for any extracted persistence/pacing helper, run host CI and VitaSDK build, and request a Vita test only once a new VPK is ready.

## Settings UI-only direction clarified (2026-11-20)
- User clarified the desired behavior is cosmetic only; do not implement max-FPS pacing or make the displayed value reflect measured FPS.
- Settings screen should always show VSync unchecked. Keep the actual Vita VSync policy OFF as it is now; do not let the game's restored desktop preference turn it on.
- Settings screen should show maximum frame rate as 30 regardless of actual frame timing or backend pacing. This is a display-only preference, not a 30 FPS cap and not an FPS counter.
- Preserve the distinction between displayed values and runtime behavior. Next code change should target only the settings UI representation in the exact game-JAR/TeaVM pipeline, with tests or generated-output verification. Do not change the render loop, swap policy, or actual frame rate to satisfy the cosmetic request.


## Spill accounting on base-level texture redefinition (2026-11-20)
- Inspected the exact VitaGL package revision pinned by the diagnostic build: `0.0.0.r1488.g2bdbe89-1`, source commit `2bdbe895ddc6a7e410a9ea55a8f53d8173c61ad8`.
- Upstream `source/textures.c::_glTexImage2D_FlatIMPL` routes only level 0 through a new base allocation; `source/utils/gpu_utils.c::gpu_alloc_texture` and `gpu_alloc_compressed_texture` call `gpu_free_texture_data(tex)` before replacing existing level-0 storage. Higher mip levels extend the current allocation. `gpu_free_texture_data` frees old storage immediately or places it on vitaGL's four-frame purge list when it was recently used.
- In this repository, spill bytes were refunded on `stsv_gl_delete_texture`, but not when `stsv_tex_image_rgba` or `stsv_tex_image_compressed` redefined the same texture ID at level 0. A redefinition that moves the texture back to a pool-backed/uncompressed/blank image could therefore leave stale spill bytes charged and unnecessarily reject later bounded spill admissions. This is an accounting/lifetime mismatch, not evidence that the underlying allocation itself leaked or the Act-transition crash is fixed.
- Fix on this commit: refund the old spill entry at level 0 before evaluating the replacement in both upload wrappers; do not refund on higher mip levels. Added a host regression case showing a pool-backed redefinition releases the old charge and allows a later bounded admission. The existing 6 MiB spill budget and 48 MiB newlib reserve are unchanged.
- The refund follows the existing delete-path accounting semantics. vitaGL may defer physical freeing for up to four frames; the 48 MiB reserve remains in place for that transient. No pool sizes, texture formats, rendering, audio, or gameplay behavior changed.
- Source fix commit: 856b9596418b0c4e8a60c4415b9c81b132136130. Host validation: passed in Actions run 44737402962 (bash -n build.sh, ./build.sh --help, make test; 53 Python tests, FramePacingStatsTest, and the native spill-tracker C test). VitaSDK validation for this exact source commit is being rerun with a local-only output policy. The 8 MiB reserve caller and long-session native heap exhaustion remain unresolved; continue with the same-binary reserve-callsite disassembly and matching device log rather than treating this accounting fix as the crash fix.

## Reserve-callsite artifact review and build-output safety (2026-11-20)
- Inspected the rerun of diagnostic build 44637871150 (attempt 2) before stopping it. Artifacts: native-callsite-disassembly ID 14628369733, native-address-symbol-report ID 14628484119, native-linker-map ID 14628982350.
- The wrapper prologue at 0x815005d4 saves LR immediately at 0x815005e2 (mov r4, lr) before the call to the real vitaGL function at 0x8150062a. The linker map resolves __wrap_vgl_reserve_data_pool=0x815005d4, real vgl_reserve_data_pool=0x815371b0, frame_elem_purge_idx=0x8223ed64, and frame_purge_list=0x8223ef98.
- The old logged address 0x8158dda3 resolves to cff_parse_font_bbox (function begins at 0x8158dd78) and is not one of the actual bl __wrap_vgl_reserve_data_pool return addresses. The previous workflow cff-callsite and draw-caller disassembly were hardcoded ranges, not the runtime caller. The reserve-callers artifact contains 87 wrapped call instructions; several are in _glDrawArrays_CustomShadersIMPL, _glDrawElements_CustomShadersIMPL, vglIndexPointer, and uniform upload functions. This static list alone does not identify which one requested 8 MiB; a runtime caller from the same binary is still required.
- Confirmed the CMake link options include --wrap=vgl_reserve_data_pool, --wrap=glDrawElements, --wrap=glBufferData, and --wrap=glBufferSubData. The linker map shows the wrapper object is the only explicit reference to the real function; the next build now emits a dynamic report of every wrapped callsite return address and any direct calls that bypass the wrapper, plus the installed VitaGL package version.
- The source change in 856b959 corrects spill-budget accounting on level-0 texture redefinition. It is not a fix for the Act-transition native heap exhaustion. The exact 8 MiB caller, allocation lifetime, and same-build runtime behavior remain unresolved.
- Build-output policy correction in this commit: remove any existing private-release STSVITA.vpk, STSVITA-slim.vpk, build-manifest.json, and STSVITA.map; remove the release upload step entirely; cancel competing in-flight cloud builds. The build may still create a local VPK on the runner for validation, but cleanup removes it and only diagnostic artifacts are retained. The proprietary input JAR is not uploaded or committed.
- This commit is expected to cancel the older in-flight attempts 44637871150 and 44737402919, then run a fresh VitaSDK build without VPK publication. Confirm the cancellation, cleanup, and build status from actual Actions jobs before considering the validation closed.
- Next concrete task: inspect the new reserve-caller-symbols and direct-reserve-calls artifacts; if all calls are wrapped, map the next same-binary [act2-diag] draw-reserve caller/size to its GL function and buffer lifetime. Do not infer a leak or change pool sizes from static callsites alone.


## Thumb LR reserve-callsite mapping correction (2026-11-20)
- Starting branch head: `b1d07005afb760d5001cf7ae06abdbe7a347125d`. Host run `44738909538` and VitaSDK run `44738909633` both completed successfully. VitaSDK job `136297238590` passed all steps, including private input retrieval, VPK packaging, reserve-callsite disassembly, Japanese-font manifest validation, and cleanup. The workflow removed three pre-existing private output assets at startup (`STSVITA.vpk`, manifest, and map); it has no output-upload step. The only retained Actions artifacts are native diagnostics; no JAR, generated asset tree, or VPK was uploaded.
- Re-inspected artifact `native-callsite-disassembly` (ID `14629719703`) and `native-address-symbol-report` (ID `14630656116`). The current binary has 87 wrapped `vgl_reserve_data_pool` callsites and zero direct calls outside the wrapper. The installed package is confirmed in the build log as VitaGL `0.0.0.r1488.g2bdbe89-1`; the version report file was empty because `pacman -Q | grep '^vitagl '` did not match the runner's package output.
- Found a callsite-report correctness gap: the wrapper saves incoming LR directly (`mov r4, lr` at `0x815005e2`). In this ARM Thumb build, a `bl` at address A returns with LR = A+4 with bit 0 set (A+5). The report previously emitted only A+4, so it did not match the raw `__builtin_return_address(0)` printed as `caller=%p`. Example: call `0x8150db12` maps to log caller `0x8150db17`, not `0x8150db16`.
- Added `tools/vitagl_reserve_map.py` to generate exact runtime caller values and symbol/function offsets from the full objdump, and `tools/test_vitagl_reserve_map.py` with tests for Thumb LR bit handling, direct-call bypass detection, and report formatting. The workflow now uses `vdpm info vitaGL` to record the package name/version and calls the tested helper instead of embedding an untested parser. Existing 87-callsite/zero-bypass result is preserved; only the mapping metadata is corrected.
- Reconfirmed the source-proven secondary GC retention hazard in the pinned VitaGL source commit `2bdbe895ddc6a7e410a9ea55a8f53d8173c61ad8`: `source/vgl.c:132-144` calls `mark_as_dirty(res)` even when overflow fallback returns NULL; `source/utils/mem_utils.h:53-61` appends that NULL to the purge list; `source/gxm.c:279-297` stops at the first NULL before advancing the purge ring. This can defer/leak later frees in that purge slot if execution continues. It is a secondary retention hazard after a failed allocation, not proof of the original crash: several reserve callers may immediately copy/dereference NULL. No safe project-side correction is justified yet because the purge-list globals/index are vitaGL-private mutable GC state and may be observed by the GC thread; do not mutate them from the wrapper or change allocator behavior without a VitaSDK/runtime-safe design.
- The same-build caller remains unknown because no matching physical-device log has been supplied. Static callsites span vertex/client-array uploads, draw paths, uniform uploads, framebuffer/readback, scene reset, and compressed/cube texture allocators. Do not treat every 8 MiB request as a draw operation. No memory-pool size, texture format, audio path, frame timing, or gameplay behavior was changed in this step.
- Next: run the new host tests/CI and inspect the next same-build diagnostic log if one becomes available. In parallel, continue classifying the exact vitaGL callsites' NULL-result handling and compressed-texture staging lifetime; only patch a path where the caller contract and cleanup boundary are proven.


## Reserve-callsite helper follow-up (2026-11-20)
- A local review immediately after the first helper commit caught over-escaped regular-expression and newline literals in the new Python script before treating its CI result as valid. Corrected the helper source and regression fixture; the corrected three-case unit suite passes locally. The first push's workflow attempt should not be used as validation. The corrected push triggers fresh host/Vita workflows; report only their confirmed conclusions.


## Thumb LR parser CI follow-up (2026-11-20)
- The first parser push `9913d3b3f2c32a54ed39e0e5ebdea5af64deb673` failed host run `44741465549`: the embedded raw-string regexes were over-escaped, so all three new parser tests found zero callsites. This was caught from the actual job log and not counted as validation.
- Corrected in `89a0bd5b56bd3d8d5ccb0e26fbcc13aea4b02ee9`. Host run `44741620834` completed successfully: `bash -n build.sh`, `./build.sh --help`, `make test`, 56 Python tests, Java `FramePacingStatsTest`, and the native spill-tracker C test.
- Added a short workflow comment documenting the Thumb LR rule. This triggers a fresh VitaSDK workflow so the corrected helper is exercised against the full native binary and the version metadata path; do not count the earlier in-flight Vita run `44741465453` because it checked out the over-escaped helper.


## Exact reserve callers and memory ownership map (2026-11-20)
- Validation for source/diagnostic commit `21b91f8705c8156a6463b895228e5afdf89bffbd`: VitaSDK run `44741857552` succeeded through VPK packaging, native disassembly, artifact upload, Japanese-font manifest validation, and cleanup. Host run `44741857593` succeeded: `bash -n build.sh`, `./build.sh --help`, `make test`, 56 Python tests, Java `FramePacingStatsTest`, and native spill-tracker C test. Build ID `21b91f8705c8-f3290d08e2cf`. The runner produced a local ~187 MiB VPK for validation, then removed the proprietary input and generated game-derived files; no VPK, manifest, JAR, or generated assets were uploaded. Only diagnostic artifacts remain.
- The corrected report was exercised against the full binary. VitaGL version is now captured in the artifact as `0.0.0.r1488.g2bdbe89-1`. There are 87 calls routed through `__wrap_vgl_reserve_data_pool` and zero direct calls to the real function outside the wrapper. Artifact IDs: native-callsite-disassembly `14632206110`, native-address-symbol-report `14631262903`, native-linker-map `14630868539`.
- Raw Thumb LR mapping is now exact: the wrapper saves LR at entry (`mov r4, lr` at `0x815005e2`), so a `bl` at A logs `caller=A+5`. The report's `caller=` field matches the runtime `[act2-diag] draw-reserve caller=%p`. This corrects the previous even-address-only report.
- Mapped the texture-staging callsites in the current binary:
  - `caller=0x81543c9f`, `gpu_alloc_compressed_texture+0xe52`: UBC2/UBC3/UBC5 transfer staging (`gpu_utils.c:744`).
  - `caller=0x81543ceb`, `gpu_alloc_compressed_texture+0xe9e`: PVRTII2BPP transfer staging (`gpu_utils.c:762`).
  - `caller=0x81543f1f`, `gpu_alloc_compressed_texture+0x10d2`: default compressed-format transfer staging (`gpu_utils.c:777`).
  - Cube equivalents: `0x81542d6b` at `gpu_alloc_compressed_cube_texture+0x5e6` (`gpu_utils.c:600`), `0x81542db7` at `+0x632` (`gpu_utils.c:618`), and `0x81542e17` at `+0x692` (`gpu_utils.c:633`).
- Source-level failure hypothesis, not yet confirmed as the observed crash: in pinned VitaGL `2bdbe895ddc6a7e410a9ea55a8f53d8173c61ad8`, `gpu_alloc_compressed_texture` first allocates permanent backing storage with `gpu_alloc_mapped_for_gpu(tex_size)` (`gpu_utils.c:717`), then for the three paths above allocates a temporary `gpu_alloc_mapped_temp(image_size)` and immediately copies to it (`744-745`, `762-763`, `777-778`). Those copy paths do not check the staging pointer for NULL. The project admission guard `stsv_tex_can_alloc(image_size,...)` checks the payload size, not the simultaneous permanent-plus-staging peak. This can make an 8 MiB staging request fail after the texture backing allocation has already consumed memory. The exact failure caller must still be observed in a same-build runtime log; do not tighten admission or drop textures speculatively because that could reduce visual quality.
- Additional static low-memory hazards to classify, not patch without proof: the mip-chain growth fallback in `gpu_alloc_compressed_texture` copies from/to the fallback allocation without a NULL check (`gpu_utils.c:701-707`); cube texture allocation reserves `face_size * 6` but the project guard sees per-face `image_size` (`gpu_utils.c:573-575`). These may be irrelevant if the game does not use the corresponding formats/cube maps.
- Audio ownership trace: `VitaAudio.newSound` reads the encoded file into a Java byte array and calls `nSoundLoad` synchronously (`VitaAudio.java:87-104`); native `stsv_sound_load` decodes PCM, uploads it with `alBufferData`, and frees the temporary PCM before returning (`audio_glue.c:137-199`). The OpenAL buffer is released by `VitaSound.dispose` -> `nSoundFree` (`VitaAudio.java:287-289`, `audio_glue.c:201-214`). Music uses `nMusicOpenPath` from `newMusic` (`VitaAudio.java:108-126`), with four 16 KiB queued buffers; `VitaMusic.dispose` removes the instance from `ACTIVE` and calls `nMusicFree` (`210-215`), which deletes the source/buffers, closes Vorbis, and frees the stream object (`audio_glue.c:400-435`). The in-memory music opener that copies the whole OGG exists but is not used by `newMusic`. This establishes release paths; it does not prove the proprietary game's dispose calls are always made. The logged large PCM malloc failure is a transient contiguous decode allocation failure, not evidence that the temporary PCM pointer itself is retained.
- No gameplay, rendering, audio, allocator, pool-size, or timing behavior changed in this run. No safe optimization is justified yet.
- Next concrete task: classify NULL-result handling at the 87 wrapped callsites and trace the three compressed-texture staging paths against the project's admission guard. If a future same-build `[act2-diag] draw-reserve` log has `caller=0x81543c9f`, `0x81543ceb`, or `0x81543f1f`, correlate it with the immediately preceding `[DIAG dxt]` path/size and decide whether a narrow allocation-safe fallback can preserve the texture without lowering quality. Do not assume the 8 MiB failure is a draw call merely because the log category is `draw-reserve`.


## Low-overhead frame history diagnostic (2026-11-21)
- Added `FrameTraceBuffer`: fixed 8-frame circular history with 11 primitive timing fields per frame (total/pre/game/swap, FreeType, subtexture, stb decode, DXT, upload, file I/O, stat). The buffer is allocated once and each frame only writes primitive values; no per-frame strings, file writes, or dynamic allocations.
- On a frame taking at least 100ms, dump the latest 8 frame records to the existing log. Dumps are rate-limited to one per 2 seconds to avoid log storms; text formatting occurs only on a dump. Existing 5-second frame-pacing summaries and >200ms hitch records remain unchanged.
- Added host regression coverage for threshold/rate limiting and circular-buffer wraparound; `make test` now compiles/runs both frame stats test classes.
- This is diagnostic-only: no game state, rendering, audio, VSync, frame limiter, asset loading, or save behavior is changed.
- Pending verification: host CI and Vita cloud build on the updated branch; then physical Vita test should confirm no perceptible impact and produce a log with `[frame-trace]` entries during stalls. Do not claim performance impact is zero until measured on hardware.


## Frame-trace verification update (2026-11-21)
- Final source commit for the diagnostic code: `62a457236dca5f9a449f39ec31be2e16dd67a0bd`.
- The frame history stores 8 frames × 11 primitive values (704 bytes of value storage), with no per-frame formatting or file I/O. It triggers at >=100ms and is rate-limited to one trace per 2 seconds.
- Packed native/file counters retain both elapsed milliseconds and call counts in the trace output.
- To avoid two synchronous stderr flushes for one slow frame, the trace and existing >200ms hitch report are combined into one log write when both apply.
- Host CI run `44793011499` passed: 56 Python tests, `FramePacingStatsTest`, and `FrameTraceBufferTest`.
- A malformed, duplicated settings-bytecode-inspection fragment in the cloud workflow was causing GitHub Actions to reject the workflow before creating a job. Restored the complete workflow from known-good build commit `21b91f8705c8156a6463b895228e5afdf89bffbd`; this removed only the broken/duplicated inspection remnants and restored the valid Vita build job.
- Vita build run `44793011314` is in progress on the final diagnostic source commit. No new VPK has been delivered yet. After a successful build, physical Vita testing is still required to assess any perceptible overhead and verify that `[frame-trace]` entries appear during slow frames.


## 2026-11-21 — vitaGL reserve-failure GC queue guard

### Runtime evidence recovered from existing logs

Reviewed the Library logs `stsvita.log` and `stsvita(1).log`; no new device run was performed.

- `stsvita.log` contains 68,410 lines and 67,128 `[act2-diag] draw-reserve` records.
- In that older failure log, the 8 MiB request from caller `0x8155be5b` has 66,969 in-pool successes, 4 successful overflow fallbacks, and 34 failed overflow fallbacks. All 34 failures have `result=0`, `invalid=1`, `idx=1`, and `size=8388608`.
- At the first failure snapshot: VRAM 95/96 MiB, RAM 70/78 MiB, PHYCONT 16/26 MiB, newlib free 2,974 KiB, newlib used 241,785 KiB of a 244,760 KiB arena. The same log window contains a PNG decode failure and `sound pcm malloc FAILED (7,862,828 bytes)`.
- The newer `stsvita(1).log` has no `invalid=1` reserve records; most of its 8 MiB requests fit in the circular pool. Do not treat every 8 MiB reservation as a fallback allocation or a leak.

### Source-level finding

The VitaGL package used by the build is `0.0.0.r1488.g2bdbe89-1`, upstream commit `2bdbe895ddc6a7e410a9ea55a8f53d8173c61ad8`.

- `source/vgl.c:137-143`: the circular-pool overflow path calls `gpu_alloc_mapped_for_cpu(size)` and unconditionally calls `mark_as_dirty(res)`, including when `res == NULL`.
- `source/gxm.c:280-296`: the deferred-free collector stops at the first NULL list entry, then rotates/resets the list index. A NULL inserted by a failed reserve can therefore hide later non-NULL deferred frees in that list slot.
- `source/vgl.c:577-595`: `scene_reset` allocates `legacy_pool_size` with `gpu_alloc_mapped_temp` and stores the result as the legacy pool pointer.
- `native/src/main.c:83-84`: the application currently passes an 8 MiB `legacy_pool_size`.
- `source/gxm.c:786-801`: circular-pool index rotation and pointer reset occur at frame end.
- `source/vgl.c:577` / `source/vgl.c:735-739`: public `vglForceAlloc` and `vglLazyFree` expose the same mapped allocator and deferred-free operation needed to mirror the overflow path without enqueuing NULL.

The old log's caller `0x8155be5b` cannot be proven against its original binary because artifact `14478524832` has expired. The current binary maps its `scene_reset` reserve call to `0x815288e6` (Thumb LR `0x815288eb`, function offset `0x13a`); the return is stored as the legacy pool and pool pointer without a NULL check. The matching 8 MiB size makes `scene_reset` a strong candidate for the old caller, but this remains unconfirmed until a log and symbol map come from the same build.

### Completed fix

Code commit: `4d343e8660044bd79823ce7fd2519ab6106b725f`.

- `native/src/glue/gl_common_glue.c` now keeps the original `__real_vgl_reserve_data_pool` fast path for in-pool requests.
- For a valid circular-pool index and an overflow request, it advances the pool pointer by the same requested size, calls `vglForceAlloc(size)`, and calls `vglLazyFree(ptr)` only when the allocation succeeded.
- A failed overflow allocation still returns NULL to the caller; this does not fabricate memory or prevent a caller-side NULL dereference. It specifically prevents `mark_as_dirty(NULL)` from truncating later deferred frees.
- Added `native/src/glue/stsv_reserve_fallback.h` and `native/tests/reserve_fallback_test.c`; the tests cover pool-boundary semantics, successful deferred free, failed allocation not being enqueued, and missing callbacks.
- Updated the CMake comment and `make test` target.

### Validation

- Host CI run `44903169338`, job `136843156289`: success. Confirmed `bash -n build.sh`, `./build.sh --help`, and `make test`; 56 Python tests and both Java tests passed. The C spill-tracker and reserve-fallback tests are part of the successful `make test` command.
- VitaSDK build run `44903169358`, job `136843156567`: success, including native compile/link and cleanup. The linker map contains `vglForceAlloc`, `vglLazyFree`, and `__wrap_vgl_reserve_data_pool`. The current binary reports 87 wrapped VitaGL callsites; the only direct references to the real reserve function are the wrapper's own fast-path branches.
- Diagnostic artifacts: callsite disassembly `14707535237`, symbol report `14707341236`, linker map `14706519533`. No VPK or game-derived artifact was uploaded; the workflow's cleanup step completed.

### Remaining work / next concrete task

1. Extend the existing `[act2-diag] mem` or reserve record with read-only `legacy_pool`, `legacy_pool_ptr`, and `legacy_pool_size` usage (the current linker map exports these symbols). This will establish whether the 8 MiB legacy pool is actually consumed before considering any change to its size.
2. Obtain a same-build runtime log to map the failing reserve caller exactly and verify whether repeated scene resets are occurring without a frame-pool rotation.
3. Determine why the newlib/VRAM pools are already near exhaustion before the first failed 8 MiB fallback. The queue guard is a defensive lifetime fix, not a demonstrated cure for the initial exhaustion. Do not change pool sizes or disable the legacy pool until its use is measured.
4. Continue to preserve visual/audio quality; no real-device success is claimed.


## 2026-11-21: measure vitaGL legacy-pool consumption

Code commit: `c65cffff2c1c0f8d0f64276306e35f61e7ebf294` (preceded by `f0e38692bc264973b13c1cbf79b54c1ed107523a`).

### Source and binary evidence

- Pinned vitaGL package: `0.0.0.r1488.g2bdbe89-1`.
- The previous native linker map (Vita build run `44903169358`, artifact `14706519533`) places `scene_reset` at `0x815287ac` and the next function, `vglSetupGarbageCollector`, at `0x81528e20`.
- `reserve-callers.txt` (artifact `14707535237`) shows the `scene_reset` call at `0x815288e6` to `__wrap_vgl_reserve_data_pool`; Thumb LR is `0x815288eb`. The linker map exports `legacy_pool_size`, `legacy_pool`, and `legacy_pool_ptr`. It does not export `legacy_pool_end` in this build, so diagnostics must not depend on that optional symbol.
- Pinned VitaGL source: `source/gxm.c` allocates `legacy_pool_size` with `gpu_alloc_mapped_temp()` during `scene_reset`, then resets `legacy_pool` and `legacy_pool_ptr` to the returned base. `source/utils/gpu_utils.h` shows that circular-pool mode implements `gpu_alloc_mapped_temp(size)` as `vgl_reserve_data_pool(size)`.
- `source/ffp.c` advances `legacy_pool_ptr` as `glVertex3f` emits vertices and advances `legacy_pool` after the immediate-mode draw. The furthest of these pointers is therefore the current high-water offset from the captured base.
- The Vita application configures an 8 MiB legacy pool. This is a per-scene/per-frame circular scratch reservation, not a persistent heap allocation. It can reduce the scratch space available to other temporary buffers and can trigger overflow fallback; it is not, by itself, evidence of a retained-memory leak.

### Diagnostic change

- `native/src/glue/gl_common_glue.c` now captures the returned base only when the wrapped caller lies in the linked `scene_reset` function range and the requested size equals `legacy_pool_size`. The range uses the pinned binary's adjacent `scene_reset` / `vglSetupGarbageCollector` symbols rather than a hard-coded absolute address.
- Existing `[act2-diag] mem` snapshots now report `legacy_base`, `legacy_pool`, `legacy_ptr`, `legacy_size`, `legacy_reserved`, `legacy_frame`, `legacy_current_frame`, `legacy_used`, `legacy_remaining`, `legacy_overrun`, and `legacy_valid`.
- The snapshot is marked invalid if the captured reserve is from a different `vglGetFrameNumber()`, preventing stale pointers from a previous circular-pool frame from being interpreted as current usage.
- The instrumentation only reads existing globals and stores the reserve result for later measurement. It does not change allocation sizes, GL state, rendering, audio, or gameplay.
- Added `native/src/glue/stsv_legacy_pool_diag.h` and `native/tests/legacy_pool_diag_test.c`; tests cover Thumb LR range matching, furthest-pointer accounting, exact capacity, overrun, invalid snapshots, and stale-frame rejection. `Makefile` includes the new C test in `make test`.

### Validation

- Host CI run `44905794764`, job `136850964376`: success. Confirmed `bash -n build.sh`, `./build.sh --help`, and `make test`; 56 Python tests, both Java tests, and the C regression-test commands completed successfully.
- VitaSDK build run `44905794828`, job `136850987137`: **in progress at handoff update**. The job has installed VitaSDK and fetched the existing private build input; VPK generation/native compile-link and the fresh linker map are still pending. Do not treat the build or new symbol references as verified until this run completes.
- The workflow is configured to upload only native diagnostic reports and to remove the JAR and generated game-derived trees. No VPK or game-derived asset is published or retained as a workflow artifact.

### Next concrete task

1. Confirm VitaSDK compile/link for `c65cffff` and inspect the new linker map/disassembly to verify the `scene_reset` function range and the `vglGetFrameNumber` reference resolve.
2. If the build succeeds, the remaining evidence for this path is a same-build Vita runtime log. Compare `legacy_used` with 8 MiB at Act transitions and correlate `draw-reserve` caller/size/fallback results. Do not reduce the pool or change other memory budgets until this usage is measured.
3. A physical Vita run is not yet confirmed. Never infer device success from build or host tests.


## 2026-11-21 — Act-transition exhaustion evidence and reserve-cursor guard

### Branch and commits
- Working branch: `optimization/baseline-profiling` only.
- Current source head before this handoff update: `9ce4d660b3932ec8e559eee81da1d5267fbd874e`.
- `5d52625`: sample legacy-pool high-water at each Java frame boundary.
- `de58bec`: include the startup GL1 loading-screen draw in that sampling.
- `9ce4d66`: saturate the circular-pool cursor after an overflow instead of advancing it beyond the limit.
- No changes to `main`, no PR/merge, and no game-derived outputs were uploaded or published.

### New evidence from the existing device log
The Library file `stsvita.log` (uploaded 2026-11-19, 68,410 lines) contains the failure sequence:
- Line 60,567, `act1-complete boss-victory`: `newlib_free=3202KB`; pool free was `49/1431/9484KB` (VRAM/RAM/PHYCONT). VRAM was already essentially exhausted at the Act 1 boundary.
- Line 68,341: PNG decode reported `bad png sig`; the same line reports heap arena 239MB, used 235MB, free 3MB, and Vita pools VRAM 95/96MB, RAM 70/78MB, PHYCONT 16/26MB.
- Line 68,346: `sound pcm malloc FAILED (7862828 bytes)`.
- Line 68,347: an 8MiB reserve overflow returned a temporary address, while the circular cursor wrapped from `0xffc91ad0 + 8MiB` to `0x491ad0`.
- Lines 68,348 onward: subsequent 8MiB reserve attempts returned NULL; the memory snapshot reports `newlib_free=2974KB` and `pool_free=49/6615/6412KB`. No individual GPU pool had 8MiB free, and newlib had less than the 7.5MiB PCM request.
- The log ends during repeated reserve failures; it contains no clean shutdown record. This is strong evidence of capacity/contiguous-allocation exhaustion, but does not prove a leak or identify the allocation owner.

The later `stsvita(2).log` (2026-11-20) is a short clean quit and does not reproduce the Act-transition failure.

### Reserve-cursor fix
The wrapper in `native/src/glue/gl_common_glue.c` previously set `circular_data_pool_ptr[idx] = before + size` even after detecting overflow. Repeated failed 8MiB requests can therefore wrap the 32-bit cursor into a low address. The wrapper now uses `stsv_reserve_pool_advance()` from `native/src/glue/stsv_reserve_fallback.h`, which saturates the cursor at the pool limit on overflow. Successful in-pool reservations are unchanged; subsequent requests still use the existing external fallback. This prevents cursor wrap/corruption but does **not** create memory or guarantee that a fallback allocation succeeds.

Regression coverage was added in `native/tests/reserve_fallback_test.c` for exact-boundary, oversized, already-over-limit, and near-`UINTPTR_MAX` cursor values.

### Legacy-pool measurement
Pinned VitaGL revision remains `0.0.0.r1488.g2bdbe89-1` (source commit `2bdbe895ddc6a7e410a9ea55a8f53d8173c61ad8`).
- Default circular pool: 32MiB split across 3 display buffers, about 10.67MiB per buffer.
- `native/src/main.c` passes an 8MiB legacy pool size to `vglInitExtended`.
- VitaGL `scene_reset` allocates this pool with `gpu_alloc_mapped_temp(legacy_pool_size)` when beginning a new scene; `ffp.c` uses the pool for GL1 immediate-mode vertices. GL20 draw paths also trigger scene reset, even when they do not use the legacy vertex pool.
- Therefore the 8MiB reservation consumes about 75% of each circular buffer and leaves about 2.67MiB for other temporary allocations. This is a plausible pressure source, not yet proven to be the caller in the old log. Do not reduce `legacy_pool_size` until measured usage is available.

The new read-only sampler records last/peak legacy bytes, valid samples, and overrun frames in the existing `[act2-diag] mem` snapshot. It samples before both Java-frame swaps and the startup loading-screen swap, with no per-frame logging or allocation. Fields: `legacy_samples`, `legacy_last_frame`, `legacy_last_used`, `legacy_peak_used`, `legacy_overrun_frames`.

### Validation
- Host CI run `44908601910` for source commit `9ce4d660b3932ec8e559eee81da1d5267fbd874e`: success.
- Confirmed commands: `bash -n build.sh`, `./build.sh --help`, `make test`.
- `make test`: 56 Python tests, both Java timing tests, and the C spill-tracker, reserve-fallback, and legacy-pool diagnostics tests all completed successfully.
- VitaSDK run `44907869400` for `de58bec` completed VPK package generation successfully, then was cancelled during callsite-disassembly after the next source commit arrived. It verified the legacy sampler compiles/links.
- VitaSDK run `44908601984` for `9ce4d66` was in progress at the time of this handoff update (VPK build step). Its result and native-map artifacts must be checked on the next continuation. The workflow is configured to remove the private game input and generated VPKs; only native diagnostic artifacts are retained. No VPK was uploaded or shared.

### Next concrete tasks
1. Finish checking VitaSDK run `44908601984`; inspect its current-build reserve-callsite map and linker symbols.
2. Map the old runtime callers `0x8155be5b` (8MiB) and `0x81577df7` (1MiB) only if a same-build map becomes available. They do not appear in the retained maps from runs `44741857552` or `44793011314`, so those maps cannot attribute the old log.
3. Use the new `legacy_peak_used` data to decide whether the 8MiB legacy reservation is wasteful. Separately trace the 7,862,828-byte PCM allocation and the 1MiB reserve owner. Do not change audio quality, rendering, or pool sizes without ownership and lifetime evidence.
4. Continue static ownership/lifetime analysis if no same-build device log is available; do not request routine user action.


## 2026-11-22 scheduled investigation: legacy-pool lifetime and build-output safety

Branch head before this handoff update: `bdd5ce912d6938903dd1fe35ecf46c49773ea46e` (`optimization/baseline-profiling` only).

### Safety correction: private cloud build removed

The preceding branch commit `b09eb94accef673ff91920e1263943b91152fbc2` had re-enabled `.github/workflows/cloud-vita-build.yml`. Its successful run `44963951089` downloaded the existing private `desktop-1.0.jar` and uploaded `STSVITA.vpk`, `STSVITA-slim.vpk`, `STSVITA.map`, and `build-manifest.json` to the private temporary release. This conflicted with the current instruction not to request/download proprietary game data or upload VPK/game-derived outputs. The VPK asset had one recorded download before cleanup; no conclusion is made about who downloaded it.

Corrective sequence:
- Commit `075da819c20d1721350027dd5b9c36416a183e2a` temporarily replaced the build workflow with a cleanup-only job; it did not download the JAR or build/upload anything.
- Cleanup run `45022426240` succeeded. Job log confirms deletion of asset IDs 777281368 (`build-manifest.json`), 777281307 (`STSVITA-slim.vpk`), 777281325 (`STSVITA.map`), and 777281015 (`STSVITA.vpk`).
- The private temporary release was re-read after cleanup; only the pre-existing `desktop-1.0.jar` remained. It was not modified by cleanup.
- Commit `bdd5ce912d6938903dd1fe35ecf46c49773ea46e` then deleted `.github/workflows/cloud-vita-build.yml` entirely, preventing future automatic retrieval of the private JAR or publication of VPKs. Do not recreate this workflow without explicit user authorization.
- No VPK, JAR, extracted assets, or generated game assets were added to the repository. `main` was not touched.

Host validation for the resulting branch head:
- Actions run `45022469787` succeeded on `bdd5ce9`.
- `bash -n build.sh`, `./build.sh --help`, and `make test` all completed successfully.
- Python suite: 56 tests passed.
- `FramePacingStatsTest` and `FrameTraceBufferTest`: passed.
- Native C tests for spill tracking, reserve fallback, and legacy-pool diagnostics all ran successfully under `make test`.
- Cleanup-only workflow run `45022426240` also succeeded. No VitaSDK build was attempted in this run because the cloud build path was removed to comply with the no-proprietary-input/no-VPK-upload rule.

### vitaGL reserve callsites and lifetime findings

Inspected the native diagnostic artifacts from run `44963951089`: artifact `native-callsite-disassembly` (14730599494), `native-address-symbol-report` (14731455719), and `native-linker-map` (14730579518). The linked library identifies as vitaGL `0.0.0.r1488.g2bdbe89-1`.

Current binary map:
- `scene_reset`: `0x81528904`
- `vglSetupGarbageCollector`: `0x81528f78`
- `scene_reset` reserve instruction: `0x81528a3e`; Thumb LR/runtime caller: `0x81528a43` (function offset `0x13a`)
- `legacy_pool_size`: `0x82238b00`
- `legacy_pool`: `0x8223ff28`
- `legacy_pool_ptr`: `0x8223ff2c`

Pinned upstream source inspected at vitaGL commit `2bdbe895ddc6a7e410a9ea55a8f53d8173c61ad8`:
- `source/gxm.c:577-597`: `scene_reset()` reserves `legacy_pool_size` via `gpu_alloc_mapped_temp()` only when `needs_end_scene == GL_FALSE`; it then sets `needs_end_scene = GL_TRUE`. Later scene resets in the same frame end/restart the GXM scene but do not reserve another legacy pool.
- `source/gxm.c:786-811`: `vglSwapBuffers()` increments the frame number, records the old circular-pool peak, rotates `vgl_circular_idx`, resets that buffer's cursor, then sets `needs_end_scene = GL_FALSE`.
- Repository `native/src/glue/gl_glue.c:stsv_swap_buffers()` calls `stsv_legacy_pool_sample_frame()` immediately before `vglSwapBuffers()`. Thus the existing legacy-pool sampler observes the completed frame before the circular pool rotates.
- Therefore the 8 MiB `scene_reset` reserve is a per-frame scratch reservation, not a persistent allocation/leak by itself. The sampler's `legacy_peak_used` and `legacy_overrun_frames` are the right evidence before considering a smaller configured legacy pool.

Prior Library log `stsvita(1).log` (uploaded 2026-11-19) contains 55,516 occurrences of the old caller `0x81597e5b` requesting 8,388,608 bytes. Its result cycles among three circular-pool bases; the observed per-buffer span is 10.6667 MiB, leaving about 2.6667 MiB after the 8 MiB reserve. Most sampled requests are in-pool; some show `overflow=1` but still return a valid fallback pointer. This repeated pattern is consistent with the per-frame legacy-pool reservation. The old caller address is from a different linked binary and must not be directly equated with the current `0x81528a43` callsite without a same-build log.

The same old log has 24 occurrences of `caller=0x815b3df7` requesting 1/2/4 MiB around texture preload and `[DIAG subtex] MARK` entries. It is likely a compressed-texture staging path, but the old address is not mapped to the current binary. Current pinned VitaGL source has several such temporary staging paths:
- `source/utils/gpu_utils.c`, `gpu_alloc_cube_texture`: `gpu_alloc_mapped_temp(tex_size)` followed by memcpy/transfer.
- `gpu_alloc_compressed_cube_texture` and `gpu_alloc_compressed_texture`: UBC/PVRTII staging calls use `gpu_alloc_mapped_temp(image_size)` followed immediately by memcpy and `sceGxmTransferCopy`, without a NULL check at those callsites.
- Compressed mip-chain growth also has a source-level unchecked fallback if both realloc and mapped allocation fail.
These are credible allocation-failure crash hazards, not proof that the 2026-11-19 caller `0x815b3df7` maps to a specific one. No upstream VitaGL source patch or rendering change was made.

### Allocation interpretation

In the pinned source, `vglForceAlloc()` delegates to `gpu_alloc_mapped_for_cpu()`. Its inner allocator tries RAM, PHYCONT, budget memory, VRAM, then external memory when enabled. A single 8 MiB request can fail even when the sum of free bytes across pools exceeds 8 MiB, because no individual pool has a sufficiently large contiguous block. The earlier log's per-pool free values (roughly 6.6 MiB RAM, 6.4 MiB PHYCONT, and 49 KiB VRAM at the relevant point) are consistent with contiguous-capacity/fragmentation pressure; they do not establish a leak. Successful overflow allocations are passed to `vglLazyFree()` for deferred reclamation. The wrapper also avoids enqueuing NULL sentinels and saturates the circular cursor at the limit.

### Next concrete task

Do not change pool sizes, texture upload behavior, allocators, or audio. The next decision depends on a Vita run with the diagnostic source already present:
1. At `[act2-diag] mem` events, capture `legacy_peak_used`, `legacy_last_used`, `legacy_overrun_frames`, `legacy_valid`, and the current pool/newlib free fields.
2. Correlate any `[act2-diag] draw-reserve` failures by `caller`, `size`, `overflow`, `invalid`, `idx`, and circular `ptr/limit`.
3. If the 8 MiB legacy pool high-water is consistently far below 8 MiB, consider a small reduction with an explicit safety margin and regression/compile validation. If it approaches the limit, do not reduce it; investigate the exact texture-staging caller and GC pressure instead.

The diagnostic VPK produced by run `44963951089` was deleted from the private release as part of the safety cleanup. No new VPK is available. If that exact diagnostic build is already installed on the Vita, no reinstall is needed for the next log capture. Otherwise a local build requires the user's own legal game installation/JAR and VitaSDK; do not upload either input or any generated VPK.


### Follow-up evidence from existing Vita logs and audio ownership

The two Library logs were re-queried by exact patterns rather than relying only on prior summaries:

- `stsvita.log` contains 34 `invalid=1` matches for the 8,388,608-byte reserve at old caller `0x8155be5b`. A representative event is immediately followed by `[act2-diag] mem event=draw-reserve-INVALID`: `pool_free=49/6615/6412KB`, `newlib_free=2974KB`, `used=241785KB`, `arena=244760KB`. The failed fallback therefore occurred with no individual RAM/PHYCONT/VRAM pool having an 8 MiB contiguous free block. The old wrapper's post-failure cursor wrapped to a low address (`post_ptr=0x491ad0)); current source has the saturating-cursor fix, so that old corruption mechanism is no longer present in the current source. The allocation can still fail.
- The old caller `0x8155be5b` is not mapped by the current binary's linker map. The earlier artifact ID 14478524832 is no longer retrievable (GitHub API 404); the newer artifact 14730599494 maps only the newer binary. Do not infer that the old caller is `scene_reset` merely because the request size is 8 MiB.
- `stsvita(1).log` contains `[audio] sound pcm malloc FAILED (1416960 bytes)`. This is a large contiguous SFX decode allocation failure, not evidence of a retained PCM buffer.

Current audio ownership inspected in `native/src/glue/audio_glue.c`:
- `stsv_sound_load()` (lines 137-198) obtains the exact decoded PCM size from `ov_pcm_total()`, allocates one buffer, decodes into it, passes it to `alBufferData()`, then immediately `free()`s the PCM. If the initial allocation fails, it logs and returns 0 after `ov_clear()`. `stsv_sound_free()` (201 onward) stops any source bound to the AL buffer and deletes the AL buffer.
- `stsv_music_open()` / `stsv_music_open_path()` retain an encoded OGG copy in `stsv_music.ogg` for the stream lifetime. `stsv_music_update()` decodes into a fixed stack chunk and recycles four AL buffers; it does not allocate a growing PCM heap buffer per update. `stsv_music_free()` stops/deletes the source, deletes all four AL buffers, clears the Vorbis decoder, and frees the encoded copy and stream object (429-439). Java `Music.dispose()` calls native free and removes the object from the active set; `Sound.dispose()` calls native sound free.
- No missing PCM free or obvious music-handle leak was found in these paths. The 1,416,960-byte failure is consistent with heap fragmentation/capacity pressure at the point of a large SFX decode, but its precise trigger and the lifetime of all game-owned Sound objects still need runtime correlation.

The old `stsvita(1).log` shows the 8 MiB caller `0x81597e5b` cycling through three circular-pool bases for 55,516 requests, with `overflow=0` in the sampled repeated draws and occasional successful overflow fallback. Combined with the pinned `scene_reset()` / `vglSwapBuffers()` source semantics, this supports a per-frame legacy scratch reservation in that older build, not a cumulative 8 MiB leak. It does not resolve the separate old caller `0x8155be5b` that failed in `stsvita.log`.

No allocator, texture, audio, or rendering code was changed. The next required measurement remains a log from the diagnostic build containing `legacy_peak_used` / `legacy_overrun_frames` and same-build caller addresses. Until that data exists, do not reduce the 8 MiB legacy pool or change audio/texture quality.



## 2026-11-22 — compressed mip-chain allocation preflight gap

Branch head before this handoff update: `da9a88f109aa478180eb70b3edaf908d2cae0e66` (`optimization/baseline-profiling` only).

### New pinned-source finding

Rechecked the exact VitaGL source used by the linked build: `Rinnegatamante/vitaGL` commit `2bdbe895ddc6a7e410a9ea55a8f53d8173c61ad8` (the linked package was previously identified as `0.0.0.r1488.g2bdbe89-1`).

The repository's compressed-texture admission guard and VitaGL's actual mip-chain allocation use different sizes:

- `native/src/glue/gl_common_glue.c:770-799` infers the actual upload dimensions from `image_size`, then calls `stsv_tex_can_alloc((size_t) image_size, up_w, up_h, "-compressed")` before `glCompressedTexImage2D`.
- In pinned VitaGL `source/utils/gpu_utils.c:663-718`, `gpu_alloc_compressed_texture()` computes `tex_size` with `gpu_get_compressed_mipchain_size(mip_level, aligned_max_width, aligned_max_height, format)`. For mip levels above zero, that is the cumulative storage for levels 0 through the requested level, not just the current `image_size`.
- If `vgl_realloc(tex->data, tex_size)` fails, VitaGL allocates a new full `tex_size` while the old texture data is still live, copies the old mip chain, and then frees the old storage. The fallback does not check `texture_data` before `vgl_memcpy(texture_data, ...)` at lines 701-707.
- Therefore the current guard can admit a mip-level upload based on only the current level's compressed bytes even though VitaGL may need a contiguous allocation for the entire mip chain. This is a credible false-admission / OOM-crash path when the realloc cannot grow in place; it is not proof that this path caused the reported Act-transition crash.

The same pinned function has a second unchecked temporary-allocation path:
- `source/utils/gpu_utils.c:740-779` allocates `gpu_alloc_mapped_temp(image_size)` for UBC/PVRTII staging and immediately copies into it without a NULL check.
- Pinned `source/utils/gpu_utils.h` defines `gpu_alloc_mapped_temp()` as `vgl_reserve_data_pool(size)` when the circular pool is enabled. The repository's existing `__wrap_vgl_reserve_data_pool` therefore observes these staging requests too; a same-build caller map can distinguish them from `scene_reset`'s legacy-pool reserve.
- The existing texture preflight's `stsv_pool_maxfree()` is a coarse free-byte snapshot (maximum across VRAM/RAM/PHYCONT), not a reservation of the exact contiguous block or the full mip-chain allocation. The spill probe checks newlib headroom, but does not by itself prove that a mapped GPU allocation of the later full-chain size will succeed.

### Accounting implication

`stsv_spill_tracker` is keyed by texture ID and `stsv_spill_tracker_admit()` replaces the entry's byte count on each admission. Since the current call passes the per-level `image_size`, the tracked spill amount for a mipmapped texture can represent only the most recently admitted mip level rather than the cumulative backing allocation. The tracker may therefore understate the size of a mipmapped texture. Whether that affects an actual allocation depends on the format, mip upload sequence, whether `vgl_realloc` grows in place, and which memory pool owns the backing storage.

### Why no code change was made

A safe correction needs the base-level dimensions, VitaGL format mapping, mip count, and reallocation lifetime for the exact affected texture. A conservative full-chain admission check could reject valid in-place reallocations and blank textures earlier; changing the spill budget accounting without modeling the old+new peak could also permit a failed reallocation. No visual-quality or allocator behavior change is justified without a same-build runtime trace.

### Next concrete task

1. When a log from the current diagnostic binary is available, correlate each failing `draw-reserve` `caller/size` with the pinned linker map. A caller in the UBC/PVRTII branches around VitaGL `gpu_utils.c:744-779` identifies a temporary staging request; the `scene_reset` callsite remains separately recognizable.
2. If the caller is a compressed staging path, inspect adjacent `[DIAG dxt]` / `[DIAG subtex]` records and add only the missing texture ID, mip level, base dimensions, and upload size to the existing log if needed.
3. For a mip-growth failure, record the base texture dimensions, format, `mip_level`, per-level `image_size`, computed cumulative `tex_size`, current spill-tracker entry, and whether the same-mspace realloc succeeded. Only then decide whether to add a conservative admission check or a VitaGL source patch.
4. Do not change the 8 MiB legacy pool, spill budget, texture quality, audio, or allocator behavior based on this source-only hypothesis.

No C/Java/runtime source or tests were changed in this run. No proprietary game input was retrieved, no VPK/game-derived output was built or uploaded, and no Vita hardware success is claimed. The last confirmed host CI remains run `45022469787` on the immediately preceding source state; this handoff-only update does not alter the tested code.



## 2026-11-23 — compressed mip-chain allocation and spill-accounting follow-up

Source branch head before this handoff update: `7ace99f9bc6d2e1e2b3634a0a68ba76012e9f30e` (`optimization/baseline-profiling`). No source-code commits appeared after the 2026-11-22 analysis; this run continued from that exact head.

### Exact pinned VitaGL allocation semantics

Inspected the pinned VitaGL source directly at `Rinnegatamante/vitaGL` commit `2bdbe895ddc6a7e410a9ea55a8f53d8173c61ad8` (the linked build package previously identified as `0.0.0.r1488.g2bdbe89-1`):

- `source/utils/gpu_utils.c:~507-535`: `gpu_get_compressed_mip_size()` calculates block storage per level. UBC1/ETC1/UBC4 use `ceil(width/4) * ceil(height/4) * 8`; UBC2/UBC3/UBC5 use the same block count times 16.
- Immediately after it, `gpu_get_compressed_mipchain_size()` sums levels 0 through the requested mip level, halving each dimension down to 1. The dimensions passed to it are the base texture dimensions rounded with `nearest_po2()`.
- `source/utils/gpu_utils.c:663-718`, `gpu_alloc_compressed_texture()`: for a mip-level upload it obtains the existing base dimensions with `vglGetTexSizes(&tex->gxm_tex)`, computes the cumulative `tex_size`, and attempts `vgl_realloc(tex->data, tex_size)` when the existing mip chain is too short.
- If that realloc fails, VitaGL requests a new full-chain allocation with `gpu_alloc_mapped_for_gpu(tex_size)` while the old `tex->data` is still live, computes the old chain size, copies the old bytes, and then frees the old texture storage. The fallback does not test the new pointer before `vgl_memcpy`; a NULL allocation can therefore become a data-abort path.
- `source/utils/mem_utils.c`, `vgl_realloc()`: an external/newlib pointer is sent to real `realloc`; an internal pool pointer uses that pool's mspace realloc (or the custom heap when enabled). A failed growth can therefore trigger the old-plus-new transient peak described above. This is a lifetime/peak-capacity issue, not evidence of a persistent leak.
- `source/utils/gpu_utils.c`, `gpu_alloc_mapped_aligned_for_gpu_inner()`: fallback allocation tries VRAM, RAM, PHYCONT, budget memory, then external memory. A single cumulative mip-chain allocation must fit one allocator path; aggregate free bytes across pools are not a guarantee.

### Current repository guard/accounting mismatch

- `native/src/glue/gl_common_glue.c:~416-444`, `stsv_tex_can_alloc()`, is currently called from `stsv_tex_image_compressed()` with the current level's `image_size`, not VitaGL's cumulative `tex_size`. Its pool test is `maxfree > need + 1 MiB`; it is a preflight heuristic, not a reservation.
- `native/src/glue/gl_common_glue.c:~748-802`: level-0 compressed redefinition refunds an old spill entry; higher mip levels intentionally do not refund it. However, when a higher mip level goes through the spill path, `stsv_spill_tracker_admit()` replaces the entry's prior byte count with the current level's `image_size`. If the base level was admitted to a pool, the pool branch returns without adding any spill charge even though VitaGL may later fall back to external memory for the full chain.
- `native/src/glue/stsv_spill_tracker.h:~25-48` implements replacement accounting. `native/tests/spill_tracker_test.c:~6-19` explicitly tests replacement semantics for re-upload. That behavior is appropriate for a level-0 redefinition but does not model mip-chain extension.
- This establishes a source-level under-accounting/false-admission possibility for mipmapped compressed textures. It does **not** establish that the affected Act-transition assets actually issue mip levels above zero, nor that this path caused the reported crash. Do not change the budget or texture admission behavior yet.

### Runtime evidence gap confirmed

The retained Library `stsvita.log` has only 10 `[DIAG dxt]` records, all boot-critical spill decisions. The current `[DIAG dxt]` lines contain dimensions, byte need, spill total, and path, but not GL texture id, mip level, internal format, base dimensions, or per-texture tracked bytes. The `[DIAG subtex] MARK` lines have texture id/path but are emitted after uploads and do not identify the compressed mip level. Thus the retained logs cannot confirm whether Act 2 has level>0 compressed uploads or whether their tracker charge is being replaced.

### Why no runtime code was changed

A full-chain preflight could reject a texture whose existing allocation can grow in place, causing a blank/reduced mip texture and a visual regression. Conversely, changing replacement accounting to cumulative without knowing whether VitaGL reallocates in place or moves the texture could overcharge the 6 MiB spill budget and reject valid content. The pinned VitaGL fallback also needs a NULL check, but the project links the prebuilt VitaSDK library; patching that internal path safely would require a separately reviewed VitaGL source/build strategy. No safe behavior change is justified from source alone.

### Next concrete task

Extend the existing bounded `[DIAG dxt]` trace only for compressed uploads with `level > 0` (and a bounded matching base-level record where needed) to capture: texture id, mip level, internal format, current level dimensions, `image_size`, base dimensions, computed cumulative mip-chain size, pool max-free, and the texture's current spill-tracker charge. Keep this read-only and bounded; do not add per-frame logging or a second diagnostics subsystem. Use the first same-build Act-transition log to decide whether a small accounting correction is warranted. Do not reduce the 8 MiB legacy pool, increase any pool, change texture/audio quality, or alter allocator behavior before that evidence exists.

### Validation and safety

- Confirmed current branch head before this handoff update: `7ace99f9bc6d2e1e2b3634a0a68ba76012e9f30e`.
- Host Actions run `45022469787`: job `host-tests` completed successfully. Its steps explicitly passed build-script syntax, `./build.sh --help`, and `make test`.
- No VitaSDK build was attempted in this run: the private cloud-build workflow was removed on 2026-11-22 to prevent proprietary JAR retrieval and VPK/game-derived output uploads. No proprietary input, extracted assets, generated assets, or VPK were accessed or created.
- No physical Vita success is claimed. No user action is required yet; source/runtime trace work remains possible without a device.


## 2026-11-24 — bounded compressed mip-chain allocation trace

### Branch and commits

- Work branch: `optimization/baseline-profiling` only.
- Source/diagnostic commit: `e8b6d4a1f00ca8fff7adbb4fa4919a3eb85c7232` — `diag: trace compressed mip allocation peaks`.
- Follow-up correctness/format cleanup: `79588c1e3a327fcc5f93a5b66175f35d032f6548` — `fix: tidy compressed mip trace metadata`.
- Branch head after this work: `79588c1e3a327fcc5f93a5b66175f35d032f6548`.
- No other branch or repository was changed.

### What changed

This extends the existing `[DIAG dxt]` path; it does not add a separate logging subsystem and does not alter texture admission, allocation, rendering, audio, or asset quality.

- `native/src/glue/stsv_compressed_mip_diag.h:28`: pure, overflow-checked mirror of the pinned vitaGL mip-chain sizing rule. It rounds base dimensions with the same `nearest_po2` bit operation, then sums block storage for levels 0 through the requested level. DXT1 uses 8-byte blocks; DXT5 uses 16-byte blocks.
- `native/src/glue/gl_common_glue.c:252`: bounded 256-entry base-level table keyed by live GL texture ID, plus a maximum of 128 emitted mip records. Base dimensions are the actual dimensions passed to vitaGL (including reduced-data DDS dimensions). Entries are cleared on level-zero redefinition and `glDeleteTextures`.
- `native/src/glue/gl_common_glue.c:700` and `833`: both compressed upload routes (RGBA-to-DXT and precompressed DXT) snapshot pool max-free, current per-texture spill charge, and total spill use before the admission call, then emit the matching mip record for level > 0.
- `native/src/glue/gl_common_glue.c:991`: texture deletion also clears the diagnostic base record.
- `native/src/glue/stsv_spill_tracker.h:51`: read-only lookup for the current spill charge by texture ID.
- `native/tests/compressed_mip_diag_test.c` and `native/tests/spill_tracker_test.c`: tests cover power-of-two rounding, cumulative DXT1/DXT5 sizes, non-power-of-two dimensions, 1x1 tail levels, invalid inputs, base-table update/clear/full behavior, and spill-charge lookup. `Makefile:126` includes the new C test in `make test`.

A `[DIAG dxt] MIP` record is bounded and includes `id`, `level`, `fmt`, current level dimensions, `image_bytes`, base-known flag and base dimensions/format, format-match flag, estimated cumulative chain bytes, block size, pool max-free bytes, per-texture spill charge, total spill use, admission result, and source path. Records are limited to 128 and filtered to City Scene uploads, large level/chain sizes (at least 512 KiB), low pool max-free (below 16 MiB), or an existing spill charge/use. The base table is 256 entries (about 4 KiB of static storage); a full table reports `base_known=0` rather than evicting a possibly live texture.

### Source basis

Verified against pinned vitaGL commit `2bdbe895ddc6a7e410a9ea55a8f53d8173c61ad8`, `source/shared.h` (`nearest_po2`) and `source/utils/gpu_utils.c` (`gpu_get_compressed_mip_size`, `gpu_get_compressed_mipchain_size`, and `gpu_alloc_compressed_texture`). The size estimate is exact for the DXT1/UBC1 and DXT5/UBC3 formats handled by these glue paths; unsupported internal formats produce `block_bytes=0` and no chain estimate.

### Validation

- Host Actions run `45388734425` for source commit `e8b6d4a`: job `host-tests` succeeded; build-script syntax, build help, and host-side test steps all completed successfully.
- Final-head Host Actions run `45388929027` for `79588c1`: job `host-tests` succeeded; steps `Check build script syntax`, `Check build help`, and `Run host-side tests` all completed successfully.
- The final-head `make test` step includes the new compressed-mip helper C test and the spill-tracker getter test.
- No VitaSDK build was run: the private cloud build was removed to avoid retrieving proprietary game inputs or uploading generated game outputs. No proprietary JAR/assets, generated game assets, or VPK were accessed, created, or uploaded in this run.
- No physical Vita result is claimed.

### Interpretation and next task

This is measurement preparation, not a memory fix. It can now distinguish a large per-level upload from the cumulative allocation VitaGL requests when extending the mip chain, and correlate that peak with the existing spill charge and largest currently free VitaGL pool.

Next, use a log from this exact diagnostic source build during the previously failing long-session/Act transition. Compare `image_bytes` with `chain_est_bytes`, check whether `base_fmt_match=1`, and correlate `id` with existing `[DIAG dxt]`, `[DIAG subtex]`, and `[act2-diag] draw-reserve` records. If the same texture's chain estimate exceeds the current spill charge or per-level admission need, that confirms an accounting mismatch for that texture but still does not by itself prove a leak. Only after same-build runtime evidence should a conservative peak/admission correction or a VitaGL NULL-fallback patch be considered. Do not enlarge pools, lower texture/audio quality, or change allocator behavior based only on this trace.


## 2026-11-25 — retained-log provenance check after compressed-mip tracing

### Branch and validation state

- Confirmed the work branch is `optimization/baseline-profiling`; branch head before this note was `236388155ed601f8a3e8b2609d5ad0dedc534551`.
- Latest source state is the 2026-11-24 compressed-mip diagnostic implementation (`e8b6d4a`, `79588c1`) plus the handoff-only commit `2363881`. No intervening source-code commit was present on the work branch.
- Latest host workflow run `45389165520` on `2363881` completed successfully. The actual `host-tests` job and each relevant step succeeded: build-script syntax, build help, and host-side tests.
- No VitaSDK/private game build was attempted. The private cloud-build workflow remains removed; no proprietary JAR, extracted/generated game assets, or VPK was accessed, created, or uploaded.

### Library log inventory and exact findings

Checked the user's Library for newer Vita logs. The newest available Vita log is `stsvita(2).log`, created 2026-11-20 18:18:58 UTC, size 438,289 bytes, 2,241 lines. The two larger logs are from 2026-11-19. There is no log uploaded after the 2026-11-24 compressed-mip trace was committed.

Parsed `stsvita(2).log`:

- 1,801 `[act2-diag] draw-reserve` records.
- 1,785 requests are 8,388,608 bytes from old caller `0x8156be5b`; 16 requests come from `0x81587df7` (nine 4 MiB, five 1 MiB, two 2 MiB).
- All 1,801 records have `invalid=0`; 1,791 have `overflow=0`, and 10 have `overflow=1`. The pool index rotates across 0/1/2 (593/607/601 records).
- No `draw-reserve-INVALID`, no `[act2-diag] mem` snapshots, no `[DIAG dxt] MIP` records, no PCM malloc failures, and no stb decode failures appear in this log.
- The process ends with `Clean shutdown successful` and `exiting with code 0`; this file does not contain the reported black-screen/audio-stop crash.
- Frame diagnostics show a 7.4 s game-thread hitch with 3.385 s attributed to I/O, 53 ms to FreeType, 7 ms to glyph sub-uploads, 68 ms to texture upload, and 79 ms to stats. This is a loading/stall observation from this session, not evidence of the Act-transition memory failure.

### Interpretation

This log predates the compressed-mip trace and cannot validate the new `MIP` fields or map its old caller address against the current binary. Its repeated successful 8 MiB reservations and normal shutdown also must not be conflated with the older failure log: the sessions/builds differ, and this run contains no memory snapshots around an Act transition.

The current `[DIAG dxt] MIP` trace is emitted before the wrapped `glCompressedTexImage2D` call and is bounded to 128 records. It records the base descriptor, per-level bytes, estimated cumulative chain bytes, preflight pool/spill state, and admission result. It is sufficient to identify whether a level>0 upload is attempted and whether the preflight is materially smaller than the VitaGL chain estimate; it cannot prove whether VitaGL's internal `vgl_realloc` grew in place or entered its old-plus-new fallback. No new post-upload marker was added because the existing unbuffered pre-call record plus subsequent log continuity is enough to establish whether the call returned; a separate marker would duplicate information before the first same-build trace is available.

### Next concrete task

1. Do not change allocator, texture admission, spill budget, audio, or rendering based on the 2026-11-19/20 logs.
2. Obtain one log from a build containing commit `79588c1` or its descendants during the previously failing Act transition. First verify whether any `[DIAG dxt] MIP` record has `base_known=0`, `base_fmt_match=0`, or `chain_est_bytes` materially greater than `image_bytes`; correlate texture ID/path with adjacent `[act2-diag] mem` and `draw-reserve` events.
3. If the trace shows a mip-chain growth near the failure, the remaining source-level distinction is whether the VitaGL realloc succeeds in place or needs a simultaneous old+new allocation. The prebuilt VitaGL library does not expose that result through the current wrapper; only then decide whether a narrowly pinned VitaGL source patch is justified.
4. Keep the current visual/audio quality and pool sizes unchanged until that evidence exists.

No C/Java runtime source or tests changed in this run. This note records a precise evidence gap; it does not claim a memory fix or physical Vita validation.


## 2026-11-26 — pinned VitaGL mip-allocation failure-path cross-check

### Branch and source provenance

- Work branch: `optimization/baseline-profiling`.
- Branch head before this note: `5566b3b7cd55ebe51cbc3e1762288b32af81801c` (`docs: record latest Vita log provenance for mip trace`).
- No repository source change was made in this run.
- Cross-checked the pinned VitaGL source at `Rinnegatamante/vitaGL` commit `2bdbe895ddc6a7e410a9ea55a8f53d8173c61ad8`, matching the previously recorded VitaSDK package revision `0.0.0.r1488.g2bdbe89-1`.

### Confirmed allocation-failure paths

1. **Compressed mip-chain growth** — `source/utils/gpu_utils.c:663-718`, especially 693-708:
   - For a higher mip level beyond the current chain, VitaGL computes the cumulative `tex_size` and calls `vgl_realloc(tex->data, tex_size)`.
   - If that fails, it allocates a second full-chain block with `gpu_alloc_mapped_for_gpu(tex_size)` while the old `tex->data` is still live.
   - The returned pointer is passed to `vgl_memcpy(texture_data, tex->data, old_data_size)` without a NULL check. Only after the copy does it call `gpu_free_texture_data(tex)`.
   - Therefore a failed second allocation can cause a NULL-destination copy; a successful fallback also has an old-plus-new transient peak. This is a real source-level failure mode, not proof that the reported Act-transition crash took this branch.

2. **Uncompressed mipmap growth** — `source/utils/gpu_utils.c:808-859`, especially 853-859:
   - `gpu_alloc_mipmaps()` has the same pattern: failed `vgl_realloc`, full-size `gpu_alloc_mapped_for_gpu(size)`, then an unchecked `vgl_memcpy(texture_data, tex->data, ...)`, followed by freeing the old data.
   - This path is relevant to non-compressed textures that request additional mip levels. It has the same NULL-destination and old-plus-new peak risks.

3. **Fallback allocator behavior**:
   - `source/utils/gpu_utils.h:42-43` maps `gpu_alloc_mapped_for_gpu(size)` to `gpu_alloc_mapped_aligned_for_gpu(MEM_ALIGNMENT, size)`.
   - `source/utils/gpu_utils.c:103-112` tries VRAM, RAM, PHYCONT, budget memory, then external/newlib memory; each individual pool must satisfy the allocation.
   - `source/utils/gpu_utils.c:236-258` then attempts unsafe GC recovery if the first pass fails.
   - `source/shared.h:49` sets `FRAME_PURGE_FREQ=4`. In the non-single-threaded GC branch, each retry waits on the GC semaphore and includes a one-second delay; in a single-threaded build it invokes the collector directly. The exact VitaSDK package GC build flags are not established here, so the delay behavior is conditional.
   - `source/utils/mem_utils.c:770-804` confirms that a failed pool/newlib realloc returns NULL while the caller still owns the old allocation; VitaGL does not free that old block until after the manual copy succeeds.

### Relation to this repository's current diagnostics

- The repository's `__wrap_vgl_reserve_data_pool()` protects the **circular draw-scratch overflow** path by using `vglForceAlloc` and calling `vglLazyFree` only for non-NULL results. It prevents vitaGL's NULL GC-list sentinel issue for that specific path.
- That wrapper does not intercept the compressed/uncompressed mip-chain fallback above: those paths call `gpu_alloc_mapped_for_gpu()`, not `vgl_reserve_data_pool()`.
- The current compressed-mip trace already records level, texture id, base descriptor, per-level bytes, cumulative estimated chain bytes, preflight pool state, spill charge, and admission. A same-build Act-transition log is still required to show whether either mip path is exercised near the failure and whether the cumulative request is materially larger than the current-level preflight.

### Safe patch shape, not yet applied

If a same-build runtime log ties the failure to one of these paths, the narrow VitaGL-side correction is to check the second allocation before copying or freeing the old texture:
- On a failed replacement allocation, return from the mip-growth helper with the existing texture allocation and mip count untouched.
- Do not free or overwrite the old texture when the new full-chain allocation is NULL.
- The new mip level is then omitted rather than corrupting the old texture or dereferencing NULL; this preserves the already-valid base image and does not lower texture/audio quality globally.
- Apply the equivalent guard to both compressed and uncompressed mip growth only if the custom VitaGL build path is adopted and the patch is reviewed against the exact pinned revision.

No patch was applied because this repository currently links the VitaSDK-provided prebuilt vitaGL library. The application-side wrappers cannot safely change the internal ownership/return behavior of these helpers. A reproducible custom VitaGL build/override path would be needed before the source fix could reach the Vita executable. Do not substitute a cumulative-size preflight alone: it can reject an allocation that would have grown in place and cause a visual regression.

### Validation and next task

- Latest branch-head Host Actions run `45613036044` on `5566b3b7cd55ebe51cbc3e1762288b32af81801c`: job `host-tests` succeeded; the actual syntax, build-help, and host-test steps all completed successfully.
- This run changed only `handoff.md`; no C/Java tests or VitaSDK build were rerun.
- No proprietary JAR/assets, generated game assets, or VPK were accessed, created, or uploaded. No physical Vita success is claimed.
- Next: continue source-only review of the VitaGL mip failure path and determine the smallest reproducible custom-library integration that can be tested without proprietary game data. Do not alter pool sizes, allocator policy, texture/audio quality, or the existing play-feel settings. A real device log from the current compressed-mip diagnostic build remains necessary to establish whether this is the reported Act-transition path.


## 2026-11-26 — older Act-transition logs reveal the actual reserve-failure boundary

### Log provenance and scope

This run searched the Library for the two older 2026-11-19 Vita logs that predate the 2026-11-24 compressed-mip trace. They had not been included in the previous handoff's detailed analysis:

- `stsvita.log`: uploaded 2026-11-19 10:43 UTC, 15,482,834 bytes, 68,410 lines.
- `stsvita(1).log`: uploaded 2026-11-19 23:23 UTC, 12,864,790 bytes, 57,160 lines.

The newer `stsvita(2).log` remains the previously reviewed clean/shorter log. The two older files are useful because they contain the earlier resource-exhaustion events, but neither includes the newer compressed-mip records.

### 2026-11-19 `stsvita.log`: hard exhaustion immediately before invalid reserve results

Parsed all 67,128 `[act2-diag] draw-reserve` records:

- 67,007 requests came from caller `0x8155be5b`; all requested exactly 8,388,608 bytes (8 MiB).
- 66,969 of those 8 MiB requests completed from the circular pool (`overflow=0 invalid=0`).
- Four overflow requests returned a non-NULL pointer.
- The final 34 overflow requests returned NULL (`overflow=1 invalid=1`), beginning at line 68,343 and continuing to the end of the file at line 68,410.
- Therefore the 8 MiB request is **not** falling back on every call. Almost all requests fit the rotating circular pool; the fallback failures are a late-session boundary condition.

The immediately preceding sequence is:

- Line 68,336: `[DIAG stb] decode FAILED reason=bad png sig`; the reason is an invalid PNG signature, not an allocation-failure message. Keep this separate from the OOM evidence.
- Line 68,337: `[DIAG vgl]` reports VRAM 95/96 MiB, RAM 70/78 MiB, PHYCONT 16/26 MiB, and external/newlib used 240 MiB.
- Line 68,341: sound PCM allocation fails for 7,862,828 bytes.
- Lines 68,343 onward: 8 MiB reserve calls from `0x8155be5b` return NULL. The associated memory snapshots show `pool_free=49/6615/6412KB`, `newlib_free=2974KB`, `used=241785KB`, `arena=244760KB`.

At that snapshot no individual VitaGL pool or external/newlib heap has an 8 MiB free allocation available. The repeated NULL results do not reduce the reported free-memory values further; the 34 failures are repeated attempts after exhaustion, not evidence of 34 additional leaks. The preceding PCM failure is consistent with the same newlib exhaustion (7.86 MiB requested versus about 2.9 MiB free).

The older binary's `post_ptr` wraps to a low address (`0x00491ad0`) after the overflow. The current repository wrapper now sets the circular cursor to the pool limit before the overflow allocation, so that old pointer-wrap behavior is already addressed. That correction cannot make an 8 MiB allocation succeed when every individual pool is below 8 MiB.

### 2026-11-19 `stsvita(1).log`: exhaustion was already present at Act 1 completion

Parsed 55,636 draw-reserve records:

- 55,516 requests of 8 MiB came from caller `0x81597e5b`.
- 55,513 fit the circular pool; three overflow requests succeeded; none returned NULL.
- The caller address differs from the other log, so it must not be mapped using a different build's ELF/disassembly.

The memory snapshots show growth during the run:

- Line 1,318 (`city-first-draw`): `pool_free=65/6424/5644KB`, `newlib_free=11465KB`, `used=223126KB`, `arena=234592KB`.
- Line 55,398 (`act1-complete boss-victory`): `pool_free=49/2455/10508KB`, `newlib_free=2158KB`, `used=242197KB`, `arena=244356KB`.

Between those checkpoints, newlib used memory rises by about 19 MiB and free memory falls by about 9 MiB; RAM-pool free space also falls by about 4 MiB. This establishes substantial retained/allocated growth before Act 2, but does not distinguish legitimate live assets from a leak.

Line 56,166 records a 1,416,960-byte sound PCM allocation failure even though this log has no invalid draw-reserve result. Thus PCM allocation can fail before the 8 MiB reserve path itself fails.

Only ten `[DIAG dxt]` records appear in this file: the nine boot-critical spill entries peak at 480 KiB, and the later memory snapshots report current tracked spill as 0 KiB. This tracked compressed-texture spill is not the large outstanding allocation visible in the heap/pool totals. It does not account for other VitaGL, game, pixmap, or audio allocations.

### Narrowing the 8 MiB caller to two VitaGL buffer paths

Rechecked the exact pinned VitaGL source (`2bdbe895ddc6a7e410a9ea55a8f53d8173c61ad8`). In this revision, the only `vgl_reserve_data_pool()` callsites in the source tree are in `source/buffers.c`:

- `buffers.c:412-430`, `glNamedBufferData()`: for a scratch buffer it reserves the full `size`. If the reserve returns NULL, it sets `GL_OUT_OF_MEMORY` under the normal error-handling build but still reaches `vgl_fast_memcpy(gpu_buf->ptr, data, size)` when `data` is non-NULL. That is a NULL-destination risk.
- `buffers.c:470-505`, `glNamedBufferSubData()`: when `last_frame` is within `FRAME_PURGE_FREQ` (4 frames), it reserves the **entire** `gpu_buf->size`, copies the unchanged prefix and suffix plus the updated range, then swaps the buffer pointer. A small subdata update can therefore request an 8 MiB scratch copy. Its NULL check is conditional on `LOG_ERRORS`; without that define, the following copies can dereference NULL.

This makes the repeated 8 MiB request plausibly a full-buffer copy caused by a recently used dynamic/stream buffer, but the old logs do not distinguish `glBufferData` from `glBufferSubData`. The exact return address is still unmapped because the matching 2026-11-19 ELF/map and the earlier `native-callsite-disassembly` artifact are no longer available. Do not map `0x8155be5b` or `0x81597e5b` against a different build.

The current repository already wraps `glBufferData` and `glBufferSubData` and logs target, offset, update size, data pointer, and draw-tracking state. On a same-build trace, correlate those records with the reserve caller/size:
- An 8 MiB `buffer-data` record identifies the allocation path.
- A small `buffer-subdata` update immediately preceding an 8 MiB reserve identifies the full-buffer copy path.
The latter should then be traced through the buffer's `size`, `scratch`, `last_frame`, and replacement lifetime before considering any optimization.

### Interpretation

The logs now establish a real native resource-exhaustion boundary: newlib is almost full, VRAM/RAM pools are nearly exhausted, PCM allocation fails, and a later 8 MiB circular-pool overflow cannot be satisfied by any single allocator pool. They do **not** prove a persistent leak. The 8 MiB requests are predominantly bounded circular-pool use; the repeated failures happen only after the broader memory pressure is already severe.

No change to pool size, buffer update semantics, texture quality, audio quality, or allocator behavior is justified from these logs alone. The current compressed-mip diagnostics remain necessary because both 2026-11-19 logs predate them.

### Validation and next task

- Current work branch before this note: `optimization/baseline-profiling`, head `cfec593630835dffc42c4d19c16bac1d9ddb0049`.
- Handoff-only commit `cfec593630835dffc42c4d19c16bac1d9ddb0049` triggered Host Actions run `45819058917`; the actual `host-tests` job completed successfully, including `bash -n build.sh`, `./build.sh --help`, and `make test`.
- No VitaSDK build or physical Vita test was performed in this run. No proprietary JAR/assets, generated game assets, or VPK were accessed or created. The old callsite-disassembly artifact is unavailable (GitHub artifact lookup returned 404).
- Next: use the existing buffer-data/subdata wrappers plus the compressed-mip trace in one matching diagnostic build to identify which buffer operation owns the 8 MiB request and whether mip-chain growth contributes to the same memory boundary. Then trace the corresponding buffer/texture lifetime. Keep the current pointer-wrap correction; do not increase pools or change buffer/texture/audio behavior without that correlation.


## 2026-11-27 — correlate each large reserve with its enclosing GL buffer operation

### Branch and source provenance

- Work branch before this note: `optimization/baseline-profiling`, head `6b141f463bfd04ccce25c47938ebd0aa9ce2dc6f`.
- The prior handoff already narrowed the pinned VitaGL revision to `2bdbe895ddc6a7e410a9ea55a8f53d8173c61ad8` (`0.0.0.r1488.g2bdbe89-1`); this run rechecked the exact buffer implementation and `glGetIntegerv` query switch at that same revision.
- No source change was made to VitaGL itself, allocator policy, buffer semantics, pool sizes, rendering, textures, or audio.

### Confirmed source behavior

- `source/buffers.c::glNamedBufferData` reserves exactly the requested `size` for scratch buffers. After a NULL reservation it sets `GL_OUT_OF_MEMORY` when error handling is enabled, but still reaches the copy if `data != NULL`; this is a source-level NULL-destination hazard.
- `source/buffers.c::glNamedBufferSubData` reserves `gpu_buf->size` (the entire buffer) when `last_frame` is within `FRAME_PURGE_FREQ`, even if the requested update is small. Its NULL guard exists only under `LOG_ERRORS`; without that define, the subsequent prefix/update/suffix copies can use a NULL destination.
- The old wrapper's standalone `buffer-subdata` log was gated on a large update size or the first City draw-tracking window. Therefore a small update outside that window could trigger an 8 MiB reserve without its enclosing operation being logged. The previous handoff's proposed correlation was incomplete for that case.
- Pinned `get_info.c::glGetIntegerv` directly supports `GL_ARRAY_BUFFER_BINDING` and `GL_ELEMENT_ARRAY_BUFFER_BINDING`; it does not implement a uniform-buffer binding query. The buffer id is a VitaGL vbo pointer stored in `GLuint`, so the trace preserves all 32 bits even when the signed `GLint` value is negative.

### Diagnostic change

- Added `native/src/glue/stsv_buffer_diag.h` to carry a bounded, stack-restored context for `glBufferData` and `glBufferSubData`.
- Extended the existing wrappers in `native/src/glue/gl_common_glue.c`. Before entering VitaGL, they capture target, known bound buffer id, offset, update size, usage, and data pointer. The context remains active only during the real GL call and is restored afterward.
- The nested `__wrap_vgl_reserve_data_pool` record now includes `gl_op`, `gl_target`, `gl_buffer`, `gl_buffer_known`, `gl_buffer_size`, `gl_offset`, `gl_update_size`, `gl_usage`, and `gl_data`.
- For `glBufferSubData`, `gl_buffer_size` is derived from the nested reserve size because the pinned VitaGL source passes `gpu_buf->size` to `vgl_reserve_data_pool`. This exposes the full allocation even when the update itself is tiny.
- Large-reserve sampling is now keyed by caller, reserve size, GL operation, and known buffer id. Different buffer objects no longer collapse into the same sampling bucket.
- The binding query is performed before entering VitaGL's buffer function, not from inside the reserve wrapper; this avoids re-entering a GL query while VitaGL's `THREAD_SAFE` section is active. It is read-only, does not allocate, and does not change GL state. Uniform-buffer ids are explicitly marked unknown rather than querying an unsupported enum.
- Extended the existing `native/tests/reserve_fallback_test.c` with three buffer-context regression cases. The existing Makefile already compiles this test, so no new test target was needed.

### Validation and limitations

- The new helper + regression cases compiled with `cc -std=c11 -Wall -Wextra -Werror` and ran successfully in a local isolated harness (exit 0).
- The GitHub Host-side checks workflow is configured for pushes to `optimization/**`. However, the available Actions lookup only returns PR-triggered runs; `fetch_commit_workflow_runs` returned no run for this push commit, and the commit status endpoint returned no status records. Therefore no GitHub CI result is claimed for this change.
- A local clone was unavailable because the execution environment could not resolve `github.com`; `bash -n build.sh`, `./build.sh --help`, and full `make test` were not run locally.
- The Vita-specific `gl_common_glue.c` translation unit was not compiled in this run; a VitaSDK build remains necessary before treating the instrumentation as build-verified.
- No proprietary JAR/assets, generated game assets, or VPK were accessed, created, or uploaded. No physical Vita result is claimed.

### Next concrete task

1. On a VitaSDK build containing this commit, confirm the new `draw-reserve` fields are present and that the build links.
2. In a same-build long-session/Act-transition log, classify the 8 MiB reserve by `gl_op`:
   - `buffer-data`: `gl_buffer_size` should equal the allocation argument; inspect its usage and buffer id.
   - `buffer-subdata`: compare the small `gl_update_size` / `gl_offset` with the 8 MiB `gl_buffer_size`; the latter is the full buffer capacity, and the source path is the recent-use copy branch.
3. Correlate the buffer id with later large reserves and existing Act memory snapshots. If the same object is repeatedly replaced, then add narrowly sampled deletion/redefinition lifetime records for that id only if the current trace still cannot establish its release boundary.
4. Keep the source-level NULL-copy hazard as a candidate, not a claimed crash root cause. Do not patch the prebuilt VitaGL library or change buffer/texture/audio behavior until a same-build trace confirms the path and a reproducible patched-library integration is available.

## 2026-11-28 — separate real exhaustion from diagnostic side effects and harden image fallback

### Latest Vita log: `stsvita(4).log`

Parsed the 2,227-line, 299,341-byte Library upload. It is from a build that predates the current GL buffer-operation context fields, so its caller addresses must not be mapped against the current binary.

- There are 193 `[act2-diag] draw-reserve` records. The 87 requests of exactly 8 MiB are from caller `0x81550a43`; all have `overflow=0 invalid=0` and are served by the circular pool. The other small overflow requests in this log return non-NULL results. There is no failed reserve in this file. This caller differs from the earlier 2026-11-19 builds and is not mapped.
- City-layer admission starts with RAM-pool free at 10,392 KB and newlib free at 11,237 KB. The eight city-scene image admissions reduce RAM-pool free to 5,016 KB while the logged newlib values remain stable.
- At the `city-music-open` marker, newlib free has fallen to 3,177 KB and used has risen by about 8 MiB. The current streaming music implementation uses four 16 KiB PCM chunks (64 KiB total per stream), so that 8 MiB step cannot be explained by the music queue itself. The marker is a time boundary, not proof that music caused the allocation.
- At `city-first-draw`, the legacy pool becomes valid with 8,388,608 bytes remaining; newlib used rises by a further ~8.1 MiB and its arena grows by ~8 MiB. This is consistent with the one-time legacy-pool reservation, not proof of a leak.
- At `act1-complete`, the snapshot is already near exhaustion: VRAM free 49 KB, RAM free 1,943 KB, PHYCONT free 9,228 KB, newlib free 2,204 KB, used 243,275 KB. The intervening growth is substantial, but the log still cannot distinguish retained game assets, OpenAL buffers, pixmaps/cache, or other native allocations.
- Startup-only pixmap accounting reports 9,985 KB live, 10,049 KB peak, 124,021 KB allocated, and 114,036 KB disposed. There are no equivalent transition snapshots in this old log.
- The final failure sequence is line 2224 `bad png sig`, line 2225 VRAM/RAM/PHYCONT near full and external/newlib used 240 MB, line 2226 a 621 ms full GC, then line 2227 a 7,862,828-byte sound PCM malloc failure. The 991,936-byte PCM failure earlier in the run has no sound path in this old log. The separate Java failure at line 2150 names `STS_BossVictoryStinger_1_v3_SFX.ogg` (82,955 encoded bytes); it must not be assumed to be the same failed allocation.

### Important diagnostic side effect removed

The old `misc_glue.c::stsv_img_load` failure logger tried malloc sizes from 64 MiB down to 1 MiB to estimate a "largest malloc". In this log it reports `largestmalloc=64MB` beside `mallinfo free=2MB`. That value is not a passive largest-free-block measurement: the logger itself attempted a 64 MiB allocation and could grow or fragment the heap immediately after an image decode failure. It ran between the bad-PNG report and the later PCM failure. This is a plausible diagnostic side effect, not proof that it caused the PCM failure.

Commit `6f0f625d79f46f49772fbf283e1e8ab6f49df1d1` removes the allocation probe. The failure log now uses passive `mallinfo.keepcost` as `topfree` and explicitly avoids any allocation while the heap is stressed.

### Source changes

Source commit `2b587c63f1e2720c058c5572f9d75691e6770cd7`:

- Added `PngHeader` to validate the full 8-byte PNG signature, 13-byte IHDR length/type, byte-array range, positive dimensions, 8,192-pixel dimension ceiling, and a 16 MiB RGBA fallback ceiling before trusting width/height.
- `Gdx2DPixmap` now rejects invalid encoded-data ranges, uses overflow-checked RGBA byte counts, frees stb's decoded allocation in a `finally`, and only preserves dimensions for a validated, bounded PNG header. Invalid/non-PNG headers use a 4x4 transparent fallback; if a bounded fallback allocation still throws OOME, it retries 4x4. The normal successful decode path and image quality are unchanged.
- Added host tests for valid/offset PNG headers, invalid signature, truncated header, bad IHDR length/type, zero/oversized/unsigned-overflow dimensions, area budget, range checks, and RGBA integer overflow.
- The existing `stsv_tex_path` is now exposed read-only to the image decoder. A failed stb decode logs the source path, input length, first eight bytes, failure reason, and passive heap snapshot. This will distinguish a corrupt PNG from a JPEG/other input or a bad slice on the next same-build log.
- Act-transition markers now also dump live pixmap accounting and the bounded image read-back cache's entry/byte count. The cache remains the existing 20 MiB LRU with a 1 MiB-per-file cap; no eviction policy or budget was changed.
- `VitaAudio.newSound` now records the requested path before reading the file. Native WAV/OGG malloc/realloc failure lines include that path and the requested PCM size. This is diagnostic only; decode, sample rate, PCM boost, and playback behavior are unchanged.

### Upstream comparison

- Rechecked `mmrmagno/stspsvita` main: still `173e9a9fa57433bd3cc9d882ae0b60bd574f7569`; no new upstream commits/files have appeared since the recorded SHA.
- Upstream `VitaAudio` uses a path-based asynchronous SFX worker and pending-play queue. It avoids the compressed Java byte-array path but still allocates decoded native PCM; adopting it would add worker/thread/queue and buffer-lifetime changes. Our current branch already passes the Java byte array directly with `Address.ofData(ogg)` and no longer creates the second unsafe ByteBuffer copy, while `VitaFileHandle.readAll` has an exact-size read path. The remaining compressed-byte saving is not yet enough evidence to justify changing synchronous sound timing/ownership, so the async upstream implementation is deferred.
- Upstream and our branch both use the same 20 MiB image LRU and 1 MiB-per-file cap. Upstream's current `Gdx2DPixmap` still has the unchecked IHDR fallback; the signature/range/area guard above is a local safety correction.
- No CJK-font, DDS, NPOT-padding, audio bitrate/sample-rate, texture-resolution, or pool-size change was adopted.

### Validation and limitations

- Host Actions run `46142294206` for source commit `2b587c6` succeeded. Actual steps: `bash -n build.sh`, `./build.sh --help`, and `make test`; all 56 Python tests and Java `FramePacingStatsTest`, `FrameTraceBufferTest`, and new `PngHeaderTest` passed.
- Host Actions run `46142418684` for source commit `6f0f625` also succeeded with the same actual steps.
- These host workflows do not compile the Vita-specific native translation units or TeaVM-link the backend. No VitaSDK build was available in this run; no proprietary JAR/assets, generated game assets, or VPK were accessed or created. No physical Vita success is claimed.

### Remaining hypotheses and next task

1. The 7.86 MiB and 991,936-byte PCM allocation failures still need exact sound paths. The next same-build log will now contain them.
2. The temporary decoded PCM is freed after `alBufferData`, but each persistent OpenAL SFX buffer is released only through `VitaSound.dispose() -> stsv_sound_free()`. Add bounded live AL-buffer count/byte accounting if the next path-correlated trace shows accumulation or missing frees; do not infer a leak from the temporary PCM malloc failure alone.
3. The new transition pixmap/cache snapshots will show whether live pixmaps or the 20 MiB image cache grow materially between city load and Act 1 completion.
4. The bad-PNG source path and first bytes remain unknown until a log from the new diagnostic build. The new 4x4 fallback prevents untrusted dimensions from causing a large allocation, but this is a safety fix, not a claimed root-cause fix.
5. The 8 MiB reserve in `stsvita(4).log` succeeded from the circular pool. Use the existing `buffer-data`/`buffer-subdata` context in a matching build before mapping any caller or changing buffer behavior.

Next concrete task: analyze a same-build Vita log for `[DIAG stb] path/head`, `topfree`, transition `[DIAG pixmap]`/`[DIAG filecache]`, and path-tagged PCM failures; correlate the new `gl_op` reserve fields. Keep audio quality, texture quality, pool sizes, and buffer semantics unchanged until those ownership paths are demonstrated.

## 2026-11-28 — bounded OpenAL SFX lifetime accounting

Source commit `b69ebcddf0db738a43687daa5bd71f43b55f9f6b` adds a fixed-capacity tracker for persistent OpenAL SFX buffers:

- After successful WAV/OGG `alBufferData`, query `AL_SIZE` and record the AL buffer ID and decoded byte count in a 512-entry static table.
- On `stsv_sound_free`, remove the same ID and subtract its recorded bytes.
- At each existing transition marker, `stsv_audio_diag` reports live SFX buffer count/bytes, peak bytes, successful load/free totals, and duplicate/untracked/unmatched accounting. It also includes the last noted sound path.
- The tracker performs no allocation, locking, or per-frame work. It does not alter decoded PCM, sample rate, boost, AL source selection, or playback. The temporary decoded PCM is still freed after `alBufferData`; this specifically measures the longer-lived OpenAL buffer ownership path. Music's separate 4 x 16 KiB streaming queue is not counted by this SFX tracker.

The standalone C test `native/tests/audio_diag_test.c` covers add/remove, byte totals and peak, duplicate IDs, unmatched frees, zero-size/untracked buffers, and table capacity. `Makefile test` now runs it. The first CI attempt exposed a test-fixture mistake (the test filled all 512 slots while one was still occupied); the fixture was corrected in `1f7d7b9b314d7424578712d7656076d22b73c186`, with the implementation unchanged.

Host Actions run `46142949550` for `1f7d7b9` succeeded. The actual job steps `Check build script syntax`, `Check build help`, and `Run host-side tests` all passed; logs show 56 Python tests, the three Java helper tests, and `audio_diag_test: PASS`.

This is instrumentation only. The next same-build Vita log should show whether SFX AL buffers accumulate across Act transitions (`loaded` vs `freed`, `sfx_live`, and `sfx_bytes`). If they remain stable, this path is less likely to explain the newlib exhaustion; if they grow, inspect the game's Sound disposal/cache lifecycle before changing it. The tracker does not prove a leak until the counts are correlated with game-owned Sound lifetimes.

Artifact note: the previously referenced `native-callsite-disassembly` artifact ID `14478524832` now returns GitHub API 404, and the run's artifact listing did not expose it. `reserve-callers.txt` and the draw-caller disassembly therefore could not be inspected in this run. No new GL buffer-callsite instrumentation was added; keep the existing buffer-operation context and preserve the next diagnostic artifact so the matching-build disassembly can be reviewed.

## 2026-11-28 — CJK font lifetime reduction and music heap attribution

Implementation branch remains `optimization/baseline-profiling`; code head for this work is `ba50aa3c8aa33d6c6c4451e68e8abd5a282b531c` (following the font-pipeline commit `b7080f0c466b942f33baab43c65548b277297934`, with executable-mode correction `d23ce2af6315fb1bed1e4645518b87e7f87d8eab`). No other branch or repository was changed.

### Upstream comparison

Upstream `mmrmagno/stspsvita` `main` remains `173e9a9fa57433bd3cc9d882ae0b60bd574f7569`; GitHub compare reports identical (0 commits, 0 files) against the previously recorded SHA. No new upstream commits were available in this run.

- **Adopted — CJK font subsetting.** Upstream's localization-driven FontTools subset is compatible with our FreeType path. `FreeType.Library.newFace()` reads the complete font file; `stsv_ft_new_memory_face()` then makes a persistent native `malloc` copy, released only by `stsv_ft_done_face()`. This is a direct native-heap lifetime cost, not just a packaged-file-size issue. The asset pipeline now subsets requested CJK fonts to ASCII plus all codepoints found in the corresponding localization directories (Japanese includes both `jpn` and `jpn2`), preserving all layout features, font names, and the .notdef outline. Retained glyph outlines are not rasterized or downscaled. If localization text is missing or a particular font cannot be subset, the original font is kept. `--no-subset-cjk-fonts` is an explicit full-font fallback. Build metadata records before/after CJK font bytes.
- **Deferred — upstream path-based SFX worker.** The upstream path loader queues a worker job, reads the compressed OGG into a native allocation, then still allocates the full decoded PCM buffer. Our current SFX path already avoids the redundant ByteBuffer copy and passes one Java byte[] directly to the native decoder. Moving the compressed copy into newlib plus adding a worker/queue does not address the failed 7.86 MB PCM allocation and could increase native-heap pressure. No audio loading behavior or timing was changed.
- **Deferred — bitrate/sample-rate changes.** The current pipeline already defaults to 32 kbps / 24 kHz. The 2026-11-20-era `stsvita(4).log` has a 991,936-byte PCM allocation failure near the Act 1 boss-victory transition, followed by the only Java `newSound FAILED` line naming `STS_BossVictoryStinger_1_v3_SFX.ogg` (82,955 encoded bytes). This is a likely correlation, not proven path attribution because that build did not log the path at the native malloc site. The final 7,862,828-byte PCM failure has no path in that old log. Do not change audio profiles until the exact failing asset and source format are confirmed and audio quality can be checked.
- **Deferred — NPOT atlas padding.** Upstream pads non-power-of-two atlas pages because of GXM sampling issues. Our current branch does not do this. No matching Vita visual corruption has been established, and padding can increase texture dimensions/VRAM use, so it is not a safe memory-stability change without a targeted atlas/VRAM test.
- **Already present — DDS and file I/O work.** DXT DDS conversion and the bounded VitaFileHandle image cache/I/O attribution are already in our branch. Quarter-resolution DDS remains disabled because of the prior visual-quality rejection. No duplicate implementation was added.

### Changes and evidence

1. `pipeline/assets.py`, `build.sh`, `Makefile`, `README.md`, and `.github/workflows/host-tests.yml` now implement and validate the CJK subset step. The new `tools/test_font_subset.py` uses a synthetic TrueType font to verify that localized characters from both Japanese directories survive, an unused CJK glyph is removed, and missing localization data leaves the original font untouched. The user can opt out for mod/custom text not represented in localization.
2. `native/src/glue/audio_glue.c` now records music-stream lifetime separately from SFX AL-buffer lifetime. `stsv_music_open_path()` logs the path and passive newlib heap delta across the synchronous open/decode-prefill operation; `stsv_music_free()` logs the released heap delta. Transition `[DIAG audio]` snapshots include live/peak/opened/freed music counts. This is fixed-capacity bookkeeping and open/free-only heap sampling; it does not add work to the per-frame music update path or change audio output.
3. The older `stsvita(4).log` has a useful but not conclusive transition clue: the snapshot labelled `city-music-open` moves newlib free from 11,237 KB to 3,177 KB and used bytes from 215,154 KB to 223,210 KB while arena size stays approximately 226,392 KB. The explicit music queue in current source is four 16 KiB buffers (64 KiB total), so that queue alone cannot explain an ~8 MB delta. The old log's marker/path relationship is not sufficient to blame the music stream; the new per-open delta and live counters will separate decoder/open allocations from retained music objects. The subsequent first-draw snapshot also expands the arena by roughly 8 MB, which remains a separate draw/texture-allocation lead.
4. The same old log's final 7,862,828-byte PCM malloc failure occurs with about 2 MB free. A preceding bad-PNG-signature decode failure is not evidence that PNG decoding caused the audio failure. Current image diagnostics already report the input path and first eight bytes; the next matching-build log is needed to identify the actual image input and the PCM sound path.

### Validation

- Host Actions run `46144257439` passed for the CJK pipeline change: `bash -n build.sh`, `./build.sh --help`, 60 Python tests, Java helper tests, and native helper tests.
- Host Actions run `46144659796` passed with native audio syntax checking enabled.
- Host Actions run `46144782496` passed on code head `ba50aa3`: `gcc -D_DEFAULT_SOURCE -std=gnu11 -Wall -Wextra -fsyntax-only -Inative/src/glue native/src/glue/audio_glue.c` had no warnings; `bash -n build.sh`, build help, 60 Python tests, Java helpers, and `audio_diag_test: PASS` all passed.
- The CJK subset integration test uses a synthetic font, not the proprietary game font files. No proprietary jar/assets were accessed or uploaded. No VitaSDK package, VPK, or physical Vita test was produced in this run; actual font-size savings and Japanese in-game glyph coverage remain unmeasured.

### Next concrete task

Use the user's existing local legal build inputs to run the full asset pipeline and record `cjk_font_bytes_before/after`; verify Japanese title/card/event text before treating the font reduction as device-validated. On the next matching-build Vita log, correlate `music-open heap_delta`, `music-free heap_delta`, `music_live/opened/freed`, SFX `sfx_live/sfx_bytes`, and the path-tagged PCM/PNG failures. Preserve the matching-build callsite-disassembly artifact; the previously referenced artifact ID `14478524832` was unavailable. Do not change audio quality, GL pools, or texture dimensions without those measurements.


## 2026-11-29 — GL1 legacy scratch attribution and measured pool reduction

Work remained exclusively on `optimization/baseline-profiling`. Branch head at the start of this run was `f72520727bf60372fd2c05609b4edde8cd55364b`; the code/test commits from this run are `6dfe81c535e62fbac0f154fde48d65330c87491a` (new config header), `b9ae61569f88abd9a9512c38ff77e6fca5e6894b` (Vita init uses the measured budget), and `69a1efbe4ceeabe0f05ec6e65dc86d792a00bba5` (host regression guard). The final handoff update is committed after those changes. No other repository or branch was modified.

### Exact 8 MiB reserve attribution

The Vita build log for run `44410431622` confirms the linked package is vitaGL `0.0.0.r1488.g2bdbe89-1`; the matching public source revision is `2bdbe895ddc6a7e410a9ea55a8f53d8173c61ad8`.

At that exact vitaGL revision:

- `source/gxm.c`'s `scene_reset()` obtains `legacy_pool_size` bytes with `gpu_alloc_mapped_temp()`.
- `source/ffp.c` uses that buffer for GL1 immediate-mode vertex scratch: `glBegin` starts the scene, `glVertex` advances the write pointer, and `glEnd` consumes the emitted vertices.
- `source/utils/gpu_utils.h` routes `gpu_alloc_mapped_temp()` through `vgl_reserve_data_pool()` when the circular pool is enabled. The overflow path allocates mapped memory and defers its release; this is a temporary allocation/lifetime path, not proof of a leak.
- `vglInitExtended()`'s first argument is this legacy GL1 scratch budget, not a texture-resolution or image-quality setting.

This resolves the large reserve mismatch for the 2026-11-28 device log. The repeated `size=8388608 caller=0x81550a43` entries are the `scene_reset()` legacy scratch reservation, not `glBufferData` or `glBufferSubData`. The existing `stsv_legacy_pool_is_scene_reset_caller()` range check in `native/src/glue/gl_common_glue.c` identifies that callsite and records the returned base only for the configured legacy-pool size. The separately logged GL buffer operations around the first City draw are only 80-byte and 12-byte requests.

The old `native-callsite-disassembly` artifact `14478524832` has expired, so its `reserve-callers.txt` and draw-caller disassembly were not available. The previous `0x8158dda3` attribution belongs to a different build and is not used to interpret this log. The current `0x81550a43` attribution is grounded by the runtime scene-reset range guard and the legacy-pool base update.

### Device-log evidence and justified change

In `stsvita(4).log`:

- The legacy scratch pool was configured as 8,388,608 bytes. Its tracked high-water was only **384 bytes** across **95,432 valid frame samples**, with **zero overrun frames**.
- At `city-first-draw`, `legacy_base` changed from circular-pool address `0x70547020` to `0x90214500`, while `legacy_size=8388608`, `legacy_reserved=8388608`, and `legacy_used=0`. The address is outside the logged circular-pool range. At the same boundary, newlib arena grew from 226,388 KB to 234,584 KB (+8,196 KB) and `uordblks` grew from 223,210 KB to 231,514 KB (+8,304 KB). This is strong evidence that an 8 MiB scene-reset scratch request spilled into external/newlib memory even though the tracked scratch high-water was only 384 bytes. It is a large transient allocation; the log does not prove that this allocation itself leaked.
- Across the City layer/transition window, VGL RAM-pool free space also fell from 10,392 KB to 3,992 KB. This is a separate texture/resource-pressure signal and is not attributed to the legacy scratch request.
- At the Act 1 completion snapshot, newlib free space was about 2,204 KB. The final 7,862,828-byte sound PCM allocation failed, and a preceding stb decode reported `bad png sig`. The old log has no native PCM path or PNG path/first-byte attribution, so neither failure is assigned a root cause here.

The 384-byte measured high-water leaves more than 2,700x headroom in a 1 MiB budget. The code now defines a 1 MiB legacy scratch budget in `native/src/glue/stsv_memory_config.h`, with a compile-time 1,024x measured-high-water floor. `native/src/main.c` passes that value to `vglInitExtended()`. The old comment that counted the 8 MiB scratch reservation as a separate memory pool was corrected: this scratch is carved from the existing circular pool. `native/tests/legacy_pool_diag_test.c` now guards the configured budget against the measured high-water. No texture, resolution, audio, font, asset, or gameplay behavior was changed; only the unused GL1 immediate-mode scratch capacity was reduced.

### PNG path review

The current `PngHeader.parse()` in `backend/stubs/src/main/java/com/badlogic/gdx/graphics/g2d/PngHeader.java` checks the complete PNG signature, 13-byte IHDR length, and IHDR chunk type before reading dimensions. It reads dimensions as unsigned 32-bit values, rejects zero and values above 8192, uses long arithmetic for RGBA area/byte overflow, and limits the transparent fallback allocation to 16 MiB. `Gdx2DPixmap` invokes this parser only after stb decode fails; an invalid signature selects the 4x4/64-byte fallback, not the 16 MiB path. `PngHeaderTest` covers bad signatures, truncated headers, invalid IHDR, zero/oversized dimensions, unsigned overflow, area overflow, and the fallback byte limit.

The native failure is from `stbi_load_from_memory()`; `VitaFileHandle.readBytes()` tags image paths, and current `misc_glue.c` failure diagnostics report path plus the first eight input bytes. The older log predates that path/head diagnostic. The bad-signature failure therefore does not explain the 7.86 MiB PCM allocation. The successful stb-decode path still validates decoded dimensions after stb returns; no oversized valid PNG is evidenced in this log, so no speculative global PNG size cap was added.

### Audio attribution still open

Current branch `audio_glue.c` already has passive music-open/free heap deltas, live/opened/freed music counts, and path-tagged SFX PCM allocation failures. The old `stsvita(4).log` predates those diagnostics. The 991,936-byte allocation failure and the Java-side `newSound FAILED` naming `STS_BossVictoryStinger_1_v3_SFX.ogg` are a likely nearby correlation, but the final 7,862,828-byte failure remains unassigned to a sound path. Do not conflate the two failures or change bitrate/sample-rate until the same-build log identifies the exact asset and source format.

### Upstream comparison

Upstream `mmrmagno/stspsvita` `main` is now `fe544133a3c0b94ac2549352a1503bea872adae3` (release 1.0.4), **9 commits / 14 changed files** ahead of the previously recorded `173e9a9fa57433bd3cc9d882ae0b60bd574f7569`.

- **Deferred — path-based asynchronous SFX loading.** It avoids the Java byte-array path but still allocates decoded native PCM, and introduces worker/queue lifetime. It does not reduce the failing 7.86 MiB PCM requirement. Our current direct byte-array bridge already avoids the redundant ByteBuffer copy. No adoption.
- **Deferred — asynchronous music open/prefill worker.** It can move file open and initial Vorbis prefill off the game thread, but retains the native decoder/PCM work and adds thread stack, synchronization, and shutdown/lifetime complexity. No evidence it fixes memory ownership; no adoption.
- **Deferred — `RoomGc` threshold.** Upstream requests GC only in fights or below 32 MiB Java free memory. The old log's full GC increased Java free from roughly 53.7 MiB to 74.1 MiB while native newlib free remained near 2 MiB. This is not a native-heap fix and could delay Java cleanup; no adoption.
- **Already present — 32 kbps / 24 kHz audio profile and CJK font subsetting.** Our branch already has the profile and localization-driven subset, plus explicit no-subset fallback and before/after metadata. No audio-quality or font behavior change this run.
- **Already present / not a new memory fix — DDS conversion and bounded image read cache.** Upstream's `VitaFileHandle` additions are write-timing attribution, not a replacement image cache. NPOT padding and linker-segment changes were not adopted because they do not address the demonstrated legacy scratch over-reservation and can increase texture footprint or alter ELF layout. Save-backup and benchmark changes are unrelated.

### Validation and remaining blocker

- The targeted host C regression test for the legacy-pool diagnostic/config passed with `-std=c11 -Wall -Wextra -Werror`.
- `native/src/main.c` passed a host syntax-only compile using minimal Vita API stubs. This is not a VitaSDK compile/link.
- The current `.github/workflows/host-tests.yml` runs on pushes to `optimization/**` and includes `bash -n build.sh`, `./build.sh --help`, and `make test`. The last verified full host run, `46144782496`, passed on the parent code head `ba50aa3`. The current GitHub connector did not expose a push-run ID/status for commit `69a1efb`, so the new full host run is not claimed as passed. `build.sh` itself is unchanged since the previous successful run.
- No VitaSDK compile/link or private VPK workflow was triggered for this change; no proprietary jar, game assets, or VPK were accessed or uploaded. The old VitaSDK build run `44410431622` confirms the vitaGL revision but predates the current source changes.

**Next concrete task — physical Vita validation is now the only remaining evidence needed for this change.** Build the current `optimization/baseline-profiling` branch using the user's existing local legal inputs, then test from a fresh process through the Act 1 → Act 2 transition and continue a long session. Confirm the runtime reports `legacy_size=1048576`, `legacy_peak_used` remains comfortably below 1 MiB, `legacy_overrun_frames=0`, and the 8 MiB `scene_reset` reservation is reduced to 1 MiB without a new external fallback. Also capture the current `[DIAG audio]` music-open/free and SFX path/PCM records, plus `[DIAG stb]` PNG path/head if the failure recurs. Retrieve `ux0:data/stsvita/stsvita.log` before relaunching, since startup truncates it. If the legacy high-water approaches 1 MiB or any overrun occurs, revert the pool-size change before further gameplay testing.


## 2026-12-01 — legacy scratch sampling audit and PCM failure attribution

The active branch at the start of this run was `optimization/baseline-profiling` at `c4abcd75b702269d3205a3dbb7ffc783fb3db866`. No other branch or repository was changed.

### Legacy scratch measurement validity

A source-level audit of the exact vitaGL revision already identified by the matching diagnostic build (`0.0.0.r1488.g2bdbe89-1`, source `2bdbe895ddc6a7e410a9ea55a8f53d8173c61ad8`) confirms the 384-byte high-water measurement covers the active GL1 scratch allocation at the frame boundary:

- `native/src/glue/gl_glue.c::stsv_swap_buffers()` calls `stsv_legacy_pool_sample_frame()` immediately before `vglSwapBuffers()`, before vitaGL advances its frame number and rotates the circular pool.
- vitaGL `glVertex3f()` advances `legacy_pool_ptr` as each vertex is written; `glEnd()` advances `legacy_pool` by the emitted vertex stride. The sampler measures the furthest of those two pointers, so it includes both an in-progress batch and completed draws.
- `scene_reset()` obtains a new legacy pool only when `needs_end_scene` is false, then sets it true. Further `scene_reset()` calls in the same frame (including `glFlush`/`glFinish`) only end the active scene; they do not allocate another legacy pool. `vglSwapBuffers()` resets `needs_end_scene` to false for the next frame. Thus there is at most one legacy-pool reservation per frame, and the per-frame sampler does not miss an earlier same-frame reservation.
- The measured 384-byte high-water across 95,432 valid frames is therefore a valid measurement of this one-per-frame scratch allocation for the observed workload. It is not proof that every possible game state or future GL1 workload stays below 1 MiB; the physical test remains necessary.

### PCM allocation-failure diagnostics

The current SFX loader is synchronous: `VitaAudio.newSound()` passes the Java-owned encoded OGG byte array directly to `stsv_sound_load()` (no redundant ByteBuffer copy and no native compressed-OGG copy). The native loader computes a contiguous PCM request from `ov_pcm_total()`, allocates that PCM block, decodes into it, uploads it to OpenAL, and frees the temporary PCM immediately after `alBufferData()`. The persistent OpenAL buffer has separate live-byte/load/free accounting.

This run adds failure-only metadata to the native PCM `malloc` and `realloc` failure records:

- sound path and encoded OGG byte count;
- requested PCM capacity and, for realloc, bytes already decoded;
- channel count, sample rate, and total PCM frames;
- passive newlib heap arena/used/free/top-chunk values and free-block count.

The heap snapshot performs no probe allocation and runs only after an allocation has already failed. `topfree` is the allocator's top chunk, not a guaranteed largest-free-block measurement; the total-free and block-count fields provide additional fragmentation context. The diagnostic does not change decoding, sample rate, gain, OpenAL upload, or sound lifetime. The older `stsvita(4).log` predates these fields, so its final 7,862,828-byte failure remains unassigned.

### Upstream comparison

Upstream `mmrmagno/stspsvita` `main` was checked on 2026-12-01 and remains `fe544133a3c0b94ac2549352a1503bea872adae3`. Comparing the previously recorded SHA to current HEAD (`fe544...` to `fe544...`) yields **0 new commits and 0 changed files**.

The already-reviewed upstream SFX path loader remains deferred: it queues a worker, reads the compressed OGG into a native allocation, and then still allocates the full decoded PCM block. Compared with this branch's direct Java byte-array bridge, it shifts the compressed copy from the Java heap into the already-constrained native/newlib heap and adds a worker stack/queue; it does not remove the failing PCM allocation. The upstream music worker moves stream pumping/opening off the game thread but retains decoder/stream buffers and adds a detached thread stack and synchronization. Neither is adopted as a memory-capacity fix. The upstream `RoomGc` threshold affects Java heap collection, not the native newlib allocation failure.

### Validation

- Host Actions run **46261968463** completed successfully on this exact pre-change branch head `c4abcd75b702269d3205a3dbb7ffc783fb3db866`. All job steps passed: native audio glue syntax, `bash -n build.sh`, `./build.sh --help`, and `make test`. The test step passed 60 Python tests, Java frame-pacing/frame-trace/PNG-header tests, and native audio diagnostics; `make test` also compiles and runs `legacy_pool_diag_test.c`.
- Source commit `ceff05a1d633745c03a92dce00925c40d155e750` (`diag(audio): report PCM allocation context`) was validated by Host Actions run **46638817096** on the exact branch head. The job completed successfully: native audio glue syntax check, `bash -n build.sh`, `./build.sh --help`, and `make test` all passed. The test log reports 60 Python tests plus the Java frame-pacing, frame-trace, and PNG-header tests and the native helper-test target; `Makefile` confirms that target compiles/runs spill tracker, compressed mip diagnostics, reserve fallback, legacy pool diagnostics, and audio diagnostics. The CI run did not perform a VitaSDK compile/link.
- No VitaSDK cloud build or VPK workflow was run because it would retrieve proprietary game inputs and generate a game-derived package. No proprietary jar, extracted assets, generated game assets, or VPK were requested, uploaded, or published.
- No physical Vita test has been performed for the 1 MiB legacy scratch setting or the new failure metadata.

### Next concrete task

After the host CI for the new diagnostic commit passes, the only remaining validation is a physical Vita run using the user's existing local legal build inputs: start a fresh process, play through Act 1 to Act 2, and continue a long session. Capture `ux0:data/stsvita/stsvita.log` before relaunching. Check `legacy_size=1048576`, `legacy_peak_used`, and `legacy_overrun_frames=0`; if PCM allocation fails, the new line now contains the sound path, channels, rate, PCM frames, request size, and heap snapshot. Also retain the existing `[DIAG audio]` SFX/music lifetime totals and `[DIAG stb]` PNG path/head records if the corresponding failures recur. If legacy scratch use approaches 1 MiB or overruns, revert the pool-size reduction before continuing.


## 2026-12-02 — exact-head host validation and native audio ownership audit

The active branch is `optimization/baseline-profiling` at `b0651c4322196cee56a8e8709a1aee83e5f93ce4`. Comparing from the prior code checkpoint `c4abcd75b702269d3205a3dbb7ffc783fb3db866` shows exactly two commits ahead: `ceff05a` adds failure-only PCM allocation context in `native/src/glue/audio_glue.c`, and `b0651c4` records its CI result in this handoff. No other branch or repository was modified.

### Exact-head validation

- Host Actions run **46639081957** checked out the exact current HEAD `b0651c4322196cee56a8e8709a1aee83e5f93ce4`; the workflow job completed successfully.
- The job passed native audio glue syntax, `bash -n build.sh`, `./build.sh --help`, and `make test`. Its log reports 60 Python tests, `FramePacingStatsTest`, `FrameTraceBufferTest`, `PngHeaderTest`, and `audio_diag_test` passing; the Make target also compiles/runs the spill, compressed-mip, reserve-fallback, and legacy-pool C regression tests.
- This is host validation only. It is not a VitaSDK compile/link or a physical Vita test. No VPK workflow was run and no proprietary JAR, extracted assets, generated game assets, or VPK was accessed or uploaded.

### Native audio ownership and release paths

The exact current source was traced from the Java backend through the C loader and disposal calls:

- **SFX input:** `backend/src/main/java/com/stsvita/backend/VitaAudio.java::newSound` obtains the resolved path, records it with `nSoundNotePath`, then calls `VitaFileHandle.readBytes()` and passes the resulting Java `byte[]` backing address directly to `nSoundLoad`. There is no second ByteBuffer/pinned-array copy in this path. The encoded array remains live for the synchronous native call and is released after it returns.
- **SFX decode:** `native/src/glue/audio_glue.c::stsv_sound_load` opens the in-memory OGG callbacks, obtains `ov_pcm_total`, allocates one contiguous PCM block, decodes with `ov_read`, uploads it through `alBufferData`, then immediately frees the temporary PCM. If the initial allocation fails it calls `ov_clear`; if a growth allocation fails it frees the existing PCM and calls `ov_clear`. The source audit found no missing cleanup on those allocation-failure paths.
- **Persistent SFX ownership:** after upload, `stsv_track_sound_buffer` records the OpenAL buffer's `AL_SIZE`. `VitaAudio.VitaSound.dispose` calls `nSoundFree`; native `stsv_sound_free` removes the tracker entry and calls `alDeleteBuffers`. Thus temporary PCM and persistent OpenAL buffer storage are distinct lifetimes. A rising `sfx_live/sfx_bytes` at transition boundaries would point toward undisposed game Sound objects or failed OpenAL deletion, not a leak of the temporary PCM block.
- **WAV SFX:** the WAV path makes a temporary boosted PCM copy, uploads it, and frees that copy immediately as well.
- **Music:** `VitaAudio.newMusic` calls `nMusicOpenPath`; `stsv_music_open_path` uses `ov_fopen` on the resolved Vita path and does not retain an encoded OGG byte-array copy. The Java `VitaMusic.dispose` removes the instance from `ACTIVE` and calls `nMusicFree`. Native `stsv_music_free` stops/deletes the source and streaming buffers, calls `ov_clear`, frees the optional in-memory OGG pointer (NULL for the path-open case), removes the music tracker entry, and frees the music object. The release path exists in source; only same-build boundary logs can show whether the game actually invokes it at each Act/room transition.

### Interpretation and upstream decision

- The old `stsvita(4).log` predates the new PCM failure record, so its final 7,862,828-byte allocation failure still has no identified sound path, channel count, sample rate, PCM frame count, or contemporaneous allocator block statistics. No audio leak is proven by that log.
- The current SFX bridge still holds an encoded Java byte array during synchronous decoding, but it does not make an extra native compressed-OGG copy. A path-based `ov_fopen` SFX variant could avoid that Java array, and the existing music path proves the path API is available. However, it would not remove or shrink the native contiguous PCM allocation that failed while newlib had only about 2 MB free; it could also change the number/timing of file reads during sound creation. It is therefore deferred until a same-build failure identifies the sound and provides its encoded size and load timing. No speculative path-loader change or audio-quality change was made.
- Upstream `mmrmagno/stspsvita` `main` remains `fe544133a3c0b94ac2549352a1503bea872adae3`. Comparing the recorded SHA to current `main` returns identical refs: **0 new commits, 0 changed files**. The already-reviewed upstream path-based asynchronous SFX change is not adopted for this native-heap failure: it still allocates full decoded PCM and adds worker/queue lifetime; the direct-file synchronous alternative above remains only a measured follow-up candidate.
- The 1 MiB GL1 legacy scratch setting remains supported by the prior 384-byte high-water across 95,432 valid frames, but no physical Vita run has validated Act 2/long-session safety. No safe additional source change is justified without that run's memory and lifetime observations.

### Next concrete task

The next evidence needed remains the previously documented physical Vita test using the user's existing local legal build environment. On a fresh launch, exercise Act 1 → Act 2 and continue a long session; capture `ux0:data/stsvita/stsvita.log` before relaunching. Check `legacy_size=1048576`, `legacy_peak_used`, and `legacy_overrun_frames`; at transition markers compare `sfx_live/sfx_bytes` and `music_live/music_opened/music_freed`. If PCM allocation fails, preserve the new path/request/decoded/channels/rate/frames/heap-arena/free/topfree/free-block fields. The old log cannot answer those questions, and no code-side substitute can establish the physical memory-pool behavior.



## 2026-12-03 — exact branch-head validation and upstream recheck

The active ref was verified directly: `optimization/baseline-profiling` points to `6294d9b5d4f9bb88d42def0db62ba4ba5ad7317c`, whose parent is `b0651c4322196cee56a8e8709a1aee83e5f93ce4`. The intervening commit changes only this handoff file; no source changes were pending or silently skipped. No other branch or repository was modified.

### Exact-head CI

- Push workflow run **46874892147** checked out the exact current branch head and completed successfully.
- All steps succeeded: Java/Python setup, native audio headers, native audio glue syntax, `bash -n build.sh`, `./build.sh --help`, and host-side tests.
- This closes the previously open host-CI evidence gap for the diagnostic/source state plus its handoff-only descendant.
- It is host validation only: no VitaSDK compile/link, proprietary-input build, VPK generation, or physical Vita run occurred.

### Memory/audio audit checkpoint

The current `native/src/main.c` still configures the GL1 legacy scratch region to `STSV_LEGACY_POOL_SIZE_BYTES` (1 MiB), while `stsv_memory_config.h` enforces the 1,024x margin over the observed 384-byte high-water. The sampler remains immediately before `vglSwapBuffers`; the 1 MiB setting is not proven safe for all possible game states until physical Vita measurements exist.

The current SFX implementation still performs synchronous decode from the Java byte array, allocates a contiguous native PCM block, uploads to OpenAL, and frees that temporary block. The new failure-only diagnostic reports path, encoded size, requested/decoded PCM, channels, rate, frame count, and allocator snapshot. Persistent OpenAL SFX buffers and streamed music have separate ownership tracking/release paths. There is no new same-build device log, so it remains unknown whether the reported ~7.86 MB failure is a specific long-lived sound, a large one-off effect, fragmentation, or aggregate native pressure. No audio path, bitrate, sample rate, or lifetime behavior was changed.

### Upstream comparison

Checked `mmrmagno/stspsvita` default branch `main` again. Current SHA remains `fe544133a3c0b94ac2549352a1503bea872adae3`; compare from the previously recorded SHA to current HEAD is identical: **0 new commits, 0 changed files**. No upstream changes to adopt this run. In particular, async path-based SFX loading still cannot remove the decoded PCM allocation and adds queue/worker lifetime; bitrate/resampling remains inappropriate until the failing sound and source format are identified.

### Remaining evidence / next task

No source-only change is justified without the next physical Vita log. On a fresh process, exercise Act 1 → Act 2 and continue a long session; retrieve `ux0:data/stsvita/stsvita.log` before relaunching. Compare the legacy-pool size/high-water/overrun counters, SFX live count/bytes and load/free totals, music live/open/free totals, and any PCM failure's path/format/heap fields. If the PNG failure recurs, preserve the tagged path and first input bytes. This is the sole remaining blocker for validating the 1 MiB scratch reduction and determining whether persistent audio resources accumulate across transitions; no real-device success is claimed.


## 2026-12-09 — uploaded Vita log review (8 MiB legacy pool; successful long run)

The active branch `optimization/baseline-profiling` was compared directly with `ce3f47221b25e446b2b12fcff7328f9a35fb4049`; GitHub reports identical refs (0 commits ahead/behind). No source change was justified by this log review. No other branch or repository was modified.

### Uploaded log facts

Reviewed the newly uploaded conversation file `stsvita.log` (322,468 bytes; 2,490 lines; created 2026-12-09 11:36 UTC).

- The run reached the Silent victory flow: `GameOverScreen> PLAYTIME: 4168.19` (about 69 minutes 28 seconds), `New Main Menu Screen`, and finally `Clean shutdown successful` / `exiting with code 0`. This log therefore records a long successful game run, not a crash.
- The binary did **not** use the current 1 MiB GL1 scratch setting. It repeatedly reports `legacy_size=8388608` and `legacy_reserved=8388608`; the search found no `legacy_size=1048576`. The recorded high-water remains 384 bytes and `legacy_overrun_frames=0`, but this only describes the old 8 MiB configuration and does not validate the current 1 MiB configuration.
- At the `act1-complete boss-victory` memory marker, newlib reports `free=2319KB`, `used=241364KB`, `arena=243684KB`, `top=4KB`, `blocks=70`. This is severe low free space in that allocator snapshot.
- Near the Beyond boss-victory transition, `sound pcm malloc FAILED (1416960 bytes)` appears, followed immediately by `[gc] FULL pause 598ms req=56B free 2336->75055KB`. The game continues to VictoryRoom and the win screen. This shows one non-fatal PCM allocation failure during this successful run. The GC free counter is not explicitly identified as the same newlib arena metric, so do not treat the increase as proof that the newlib arena itself recovered or that the PCM failure caused the earlier low-free snapshot.
- A later, separate load failure is explicitly named: `newSound FAILED app0:/assets/audio/sound/STS_UnlockScreen_v1.ogg (237629 bytes)`. Do not conflate it with the earlier 1,416,960-byte PCM allocation failure; the log does not connect those events.
- No `decode FAILED` or `png sig` records occur in this file. The previous bad-PNG signature failure is not reproduced here.
- The PCM failure line lacks the path, encoded OGG size, channels, sample rate, frame count, and heap snapshot that the current failure-only diagnostic in `ceff05a` is intended to emit. The uploaded log therefore predates that diagnostic build or otherwise does not contain its output; the exact failing sound remains unidentified.
- The log contains 8 MiB `draw-reserve` requests (including caller `0x81592a43`), but without the exact matching ELF and a confirmed current build identity those addresses are not used to assign a new caller or lifetime cause.

### Interpretation

This run is useful evidence that the older 8 MiB configuration can complete a long Silent run, but it still experienced low newlib free space and a transient 1.416 MiB PCM allocation failure. It does not validate the 1 MiB change, does not establish a persistent audio leak, and does not reproduce the earlier PNG decode failure or the 7.86 MiB PCM failure. The later successful victory and clean exit also mean the PCM failure alone was not fatal in this run.

No bitrate/resampling, audio path, texture, allocator, or GL behavior change is justified from this log. Preserve audio/image quality and wait for a same-build log with the existing diagnostics.

### Exact branch CI and upstream recheck

- Current branch head before this handoff-only update: `ce3f47221b25e446b2b12fcff7328f9a35fb4049`.
- Host Actions run **47098918696** is associated with that exact commit and completed successfully. Its sole `host-tests` job passed native audio glue syntax, `bash -n build.sh`, `./build.sh --help`, and host-side tests. The job log reports 60 Python tests plus `FramePacingStatsTest`, `FrameTraceBufferTest`, `PngHeaderTest`, and `audio_diag_test` passing. This is host CI only, not a VitaSDK build or hardware test.
- Upstream `mmrmagno/stspsvita` `main` remains `fe544133a3c0b94ac2549352a1503bea872adae3`. Comparing that recorded SHA to current `main` returns identical refs: 0 new commits and 0 changed files. Previously reviewed upstream changes remain deferred for the documented ABI, memory, and regression reasons; no new upstream code was adopted.

### Next concrete task

A physical Vita run using a build from the current `optimization/baseline-profiling` head is now the only remaining validation for the 1 MiB scratch change and the failure-only PCM metadata. The current source config is `STSV_LEGACY_POOL_SIZE_BYTES = 1 MiB`; this uploaded log reports 8 MiB and cannot substitute. On the current build, capture a fresh `ux0:data/stsvita/stsvita.log` before relaunching. Verify `legacy_size=1048576`, `legacy_peak_used`, and `legacy_overrun_frames=0`; if PCM allocation fails, retain the path, encoded size, requested/decoded PCM, channels, sample rate, frames, and allocator snapshot. If PNG decode fails, retain its path and input-head bytes. Stop testing if the legacy high-water approaches 1 MiB or any overrun is reported.
