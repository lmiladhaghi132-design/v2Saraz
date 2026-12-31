# v2Saraz audit progress

Updated 2026-12-31. NOT stopped.

## Base / branch
- Base: `feature/auto-live-limit` @ `2a0e9c27c2d58ed666741b5ed24f9b73d2a65edc` VERIFIED via GitHub connector.
- New branch: `audit/ui-cleanup-2026-12-31` created from feature branch. Nothing pushed to main/feature.
- Snapshot: 843 files in tree, 787 text files downloaded via connector.
- Laptop offline; VM had no Java/SDK. Installed Temurin 21+25, Android platform/build-tools 37 locally.
- Baseline build/tests: NOT VERIFIED. Gradle cannot download plugins in VM: daemon/proxy connection reset (localhost proxy not reached by Gradle daemon; curl/Java direct test works with preferIPv4). Attempted testFdroidDebugUnitTest multiple times, fails at plugin resolution before compilation. No emulator available.
- CI workflow only triggers on main/master/feature/auto-live-limit, so audit branch push does not run CI.

## Phase 1 audit DONE (4 slices)
- A ui/xray 19 files 9939 lines: A1-A37.
- B ui outside xray: B1-B24.
- C non-UI: C1+ (most connection/VPN = ask-first).
- D cleanup/localisation: D1-D14.

## Fixed + pushed to audit branch
- 2ecade4 B1 hardware back bypassing sheets; phantom ServerHysteria2Activity manifest entry removed.
- 9626ea4 B3 AWG tunnel delete confirmation + confirm_delete_tunnel en/fa.
- 540c336 A2 switch dialog not clearing; A3 Persian-digit/decimal ping regex (hero+details); A30 details sheet reappearing after reconnect.
- Cleanup deletions D1 root MainConnectPill.kt, D2 two orphan patches, D3 index.html/script.js/styles.css, D10 dev/pre_release source sets, D11 committed fdroid release output+baseline .dm, D12 libs hev-socks5-tunnel-bin x4. Each delete_file commit on audit branch, HEAD after deletions 2677cec.
- FA missing strings translated locally, pending push.

## Remaining / next
- Push FA strings; fix safe B6/B7/B11, A25 empty state, C11/C15.
- Ask-first list: legacy ui/main deletion (D4/B5), connection/VPN/routing races C1-C10 etc, stored format C20, R8/minify D9, visual redesign A6/A7.
- Testing NOT VERIFIED: unit/lint/debug/release/emulator screenshots all pending build environment (laptop online or CI on feature branch).

## Update 2026-12-31 (later)
- 41a197f AUDIT.md + FA strings (17 missing translated, XML parsed VERIFIED).
- 79ab8fc B7 more-button labels (AppPicker/PerApp/Routing), B11 search BackHandler in GlassTopBar.
- 9e30f41 C15 QS tile receiver leak, C11 speed notification dead-job clear.
- All commits NOT VERIFIED compile/device: baseline build blocked in VM (Gradle plugin download via proxy fails), laptop offline, CI does not trigger on audit branch.
- Manual checklist: checkout audit branch, run testFdroidDebugUnitTest + lint + assembleGithubRelease; device: back with sheet open, AWG delete confirm, switch-server confirm closes, Persian ping digits, details after reconnect, search back, QS tile, FA strings.
- Ask-first remaining: D4 legacy ui/main deletion, C1-C10 VPN lifecycle/security, C20 MMKV atomicity, D9 R8/minify + dep drops, A6/A7 responsive redesign, B2 GlassSheet modality.
