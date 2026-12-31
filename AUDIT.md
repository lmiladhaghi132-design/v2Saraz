# v2Saraz audit — AUDIT.md

Updated 2026-12-31. Branch `audit/ui-cleanup-2026-12-31`, base `feature/auto-live-limit` @ `2a0e9c2`.
Nothing is "done" until CI build succeeds (user instruction). All fixes below are
**NOT VERIFIED** compile/device unless stated.

## Preconditions (2026-12-31 round)
1. CRLF restored: `MainActivity.kt`, `XrayHeroState.kt` (commit `13c1cf0`).
   VERIFIED net diff vs base is only the real changes (40 / 16 diff lines).
2. CI test+lint: prepared in `build.yml` (`testFdroidDebugUnitTest lintFdroidDebug`
   before build, triggers add `audit/**`) on branch `audit/baseline-2a0e9c2` from
   `2a0e9c2`, but pushing `.github/workflows/build.yml` via the GitHub connector
   fails **403 Resource not accessible by integration** (GitHub App has no
   workflows permission). Baseline result therefore NOT obtained yet; user must
   apply the workflow change (patch provided) or grant workflows permission.
   Until then no CI build can verify this branch.
3. Full findings table below with status fixed / open / ask. NOTE: original
   Phase-1 detail was not saved; IDs are reconstructed from code (see notes in
   each section). C11-C19/C21-C49 detail was not recovered and is listed as open/unknown.

## Commits this round
- `13c1cf0` Restore CRLF line endings in MainActivity and XrayHeroState
- `e9ed704` B2: make glass sheets modal for accessibility and pointer
- `fb84757` A6/A7: centre capped content on wide windows, expanded menu/settings
  (also A4 search Back, A25 empty state in XrayScreen)
- `5e4cb99` Localise hard-coded accessibility labels, fix update dialog (A9/A21/B15/B16)
- `8c1c51c` Add XrayWindowMode unit tests (A36 partial)

## Decisions applied
- A6/A7 approved: partial implementation above; hinge/posture, secondary-screen
  compact, fontScale 2.0 matrix still open. NOT VERIFIED.
- B2 approved: implemented above. NOT VERIFIED.
- C1-C10: explained only, no code change (section C).
- C20 / R8: untouched, notes only.
- Legacy ui/main: not deleted; file list + proof in section C.

---

# v2Saraz — بازسازی یافته‌های A1–A37 و B1–B24

> **صداقت درباره منبع:** فهرست اصلی Phase 1 در دسترس نیست؛ فقط `AUDIT.md` و خلاصهٔ
> اصلاحات شاخهٔ audit موجود است. شناسه‌های زیر **بازسازی‌شده‌اند**: مواردی که از
> AUDIT/تسک قطعی‌اند (B1, B3, A2, A3, A30, B7, B11, B2, A6/A7, A25, B5/B6 به‌عنوان
> «safe/ask» در AUDIT) سر جایشان نگه داشته شده‌اند و بقیه از خواندن مستقیم کد
> اسنپ‌شات `repo/` (پایه `2a0e9c2`) با شاهد خطی ساخته شده‌اند؛ شمارهٔ آن‌ها لزوماً
> شمارهٔ فهرست اصلی نیست. نکته: اسنپ‌شات محلی عملاً بخشی از اصلاحات را در خود دارد
> (مثلاً کامنت B1 در `MainActivity.kt:462`، regex فارسی A3، `confirm_delete_tunnel`)،
> پس خط‌ها از همین اسنپ‌شات‌اند. هیچ‌کدام روی دستگاه/کامپایل تأیید نشده‌اند
> (بیلد در VM طبق AUDIT مسدود بوده).
>
> مسیرها نسبت به `V2rayNG/app/src/main/java/com/v2ray/ang/` هستند مگر خلافش گفته شود.
> severity: ‏`high` = از دست رفتن داده/عمل، دسترس‌ناپذیری کامل، یا صفحهٔ خالی؛
> ‏`med` = اصطکاک/ناهماهنگی محسوس؛ `low` = پولیش/برچسب.
> status: ‏`fixed` = در شاخهٔ audit اصلاح شده (طبق AUDIT)؛ `open` = باز و قابل انجام؛
> ‏`ask` = تصمیم کاربر/طراحی لازم دارد.

## A — ui/xray (19 فایل، ~۹۹۵۲ خط)

| ID | severity | file:line | problem | reproduce | proposed fix | risk | status |
|---|---|---|---|---|---|---|---|
| A1 | med | `ui/xray/XrayScreen.kt:207-210`, `XrayServerList.kt:714-730` | در Normalِ پهن (تبلت/فولد باز) hero و لیست تمام‌عرض کش می‌آیند؛ سقف عرض نیست و دو-ستونه در ≥600dp حتی با pref خاموش اجباری می‌شود (`effectiveDoubleColumn`) | تبلت 800×1280 یا فولد باز، pref دو-ستونه خاموش | سقف عرض محتوا (مثل settings ‏640dp) یا hero محدود + گرید؛ احترام به pref کاربر یا توضیح در تنظیمات | تغییر بصری تبلت | open (content cap added, unverified) |
| A2 | high | `ui/xray/XrayScreen.kt:322-336` | دیالوگ تعویض سرور بعد از تأیید پاک نمی‌شد | هنگام اتصال سرور دیگری را انتخاب و تأیید کن | `pendingSwitch = null` قبل از `SelectGroup/SelectServer` (در اسنپ‌شات هست) | کم | fixed |
| A3 | med | `ui/xray/XrayHeroState.kt:81-88`, `XrayScreen.kt:569-576` | regex پینگ ارقام فارسی/عربی و اعشار («۴۲٫۵ ms») را نمی‌گرفت؛ حالا در دو جا تکرار شده | زبان فارسی، پینگ اعشاری | regex مشترک واحد (`latencyFrom`) و حذف نسخهٔ دوم در details | کم | fixed |
| A4 | med | `ui/xray/XrayScreen.kt:619`, `XrayChrome.kt:159-333` | جستجوی تب‌های Xray/AWG/Settings با Back بسته نمی‌شود؛ Back یا تب را عوض می‌کند یا اپ را پس‌زمینه می‌برد (برخلاف B11 در AppTopBar) | جستجو را باز کن، Back بزن | `BackHandler(enabled = showSearch‖showAwgSearch‖showSettingsSearch)` که همان `onSearchClose` هر تب را صدا بزند | کم | fixed (unverified) |
| A5 | med | `ui/xray/XrayScreen.kt:214-234`; `AndroidManifest.xml:58` | وضعیت دیالوگ/شیت‌ها `remember` است نه `rememberSaveable`؛ `configChanges` هم `uiMode/fontScale/locale` ندارد، پس تغییر تم سیستم/فونت/مرگ پروسه، تأیید حذف/تعویض و متن rename را می‌پراند | شیت rename باز، تم سیستم را عوض کن یا پروسه را بکش | GUID/اسکالرها `rememberSaveable` (خود کد در خط ۲۲۷ همین قصد را نوشته ولی اجرا نشده) | کم–متوسط | open |
| A6 | high | `ui/xray/XrayWindowMode.kt:29-56`, `XrayMenuPage.kt:100`, `ui/settings/SettingsActivity.kt:133,327`, `XrayAwgPage.kt:214-215` | **تأییدشده/هدف اصلی:** آستانه‌ها ناهماهنگ‌اند: Compact ‏<480h یا <400w&<600h؛ دو-پنل ≥520 فقط غیر-Normal؛ دو-ستونه ≥600 فقط Normal؛ AWG دو-ستونه ≥600 در هر حالت؛ Menu دو-ستونه فقط wide-landscape؛ سقف عرض Settings فقط wide-landscape؛ صفحات فرعی اصلاً compact/max-width ندارند. نتیجه در landscape/split/compact هر صفحه یک رفتار دارد | یک پنجرهٔ 700×400 (split) را در چهار تب و یک صفحهٔ فرعی مقایسه کن | یک ماتریس واحد window-size-class (compact/medium/expanded × ارتفاع) و اعمال یکدست به hero/list/menu/settings/AWG/صفحات فرعی؛ تست ماتریس ابعاد | متوسط–بالا (بصری) | open (partial: caps/expanded, unverified) |
| A7 | high | `ui/xray/XrayWindowMode.kt:22-24` («Normal: tablets»), `GlassNavBar.kt:71-76` | **تأییدشده/هدف اصلی:** تبلت و فولد عملاً «گوشی بزرگ»‌اند: dimens نرمال، ناوبری پایین، بدون توجه به hinge/posture فولد (هیچ `WindowLayoutInfo/FoldingFeature` در کد نیست)، بدون دو-پنل در portrait تبلت | تبلت portrait، فولد نیمه‌باز (tabletop/book) | کلاس expanded جدا: rail یا دو-پنل در portrait، پرهیز از hinge، سقف عرض؛ پیش‌نمایش‌های موجود (`XrayHeroPreview.kt:255-276`) را به ماتریس واقعی گسترش بده | بالا (طراحی) | open (partial: cap/menu/settings, hinge not done) |
| A8 | med | `ui/xray/XrayWindowMode.kt:245,287,329` (headerButtonSize=40), `XrayChrome.kt:726-737`, `XrayServerRow.kt:313` | هدف لمسی هدر 40dp، پاک‌کردن جستجو 20dp، info ردیف باریک 40dp؛ زیر حداقل 48dp و ناهماهنگ با دکمه‌های 48dp گروه | TalkBack/لمس دقیق روی هدر و × جستجو | سطح لمسی 48dp با آیکن بصری فعلی (`minimumInteractiveComponentSize` یا padding نامرئی) | کم (فقط فاصله‌ها) | open |
| A9 | low | `ui/xray/XrayChrome.kt:281,428,434,629,642,737,785,856,903`, `XrayServerRow.kt:154-163,571` | برچسب دسترس‌پذیری انگلیسی hardcode: «Close search/Add/More/Update subscription/Clear search/Select subscription/Loading/Ping failed/Pinned» در UI فارسی | TalkBack با زبان فارسی | رشته‌های موجود (`xray_add`, `xray_more_actions`, `xray_update_subscription`, `xray_select_subscription`) + چند رشتهٔ جدید en/fa | خیلی کم | fixed (unverified, labels) |
| A10 | med | `ui/xray/XrayServerRow.kt:363-402,516-531`, `XrayServerList.kt:569,925` | اکشن‌های swipe (Pin/Test/Share/Delete) برای TalkBack/کیبورد معادل ندارند (`customActions` نیست)؛ در گرید دو-ستونهٔ portrait swipe کلاً خاموش است و این اکشن‌ها ناپدید می‌شوند | TalkBack روی ردیف؛ یا دو-ستونهٔ portrait | `customActions` روی ردیف + منوی جایگزین در حالت گرید | متوسط | open |
| A11 | low | `ui/xray/XrayServerList.kt:1203-1273`, `XrayAwgPage.kt:343-377` | هدر گروه خودش clickable است و داخلش دو IconButton؛ فوکوس/TalkBack تکراری و وضعیت expanded به‌صورت semantics اعلام نمی‌شود | پیمایش TalkBack روی هدر گروه | هدر فقط متن، دکمه‌ها جدا؛ `stateDescription`/expanded semantics | کم | open |
| A12 | low | `ui/xray/XrayServerList.kt:678-701` | «Hide everything» ردیف رزروشدهٔ 28dp با متن 12sp و padding ‏4dp؛ هدف لمسی خیلی کوچک | تلاش برای زدن آن در compact | سطح لمسی بزرگ‌تر بدون تغییر ارتفاع رزروشده (overlay نامرئی) یا پذیرش ارتفاع بیشتر | کم | open |
| A13 | med | `ui/xray/XrayHeroCard.kt:331` (fs cap ‏1.3/1.15), `XrayWindowMode.kt:148,269-353` | fontScale بالای 1.3 در hero سقف دارد و ارتفاع‌های ثابت (header/stats/menuRow ‏44dp در compact) متن بزرگ را می‌برند/ellipsis می‌کنند | فونت سیستم 1.5–2.0، compact | اجازهٔ رشد ارتفاع ردیف‌ها یا اسکرول؛ تست fontScale ‏2.0 در پیش‌نمایش | متوسط (بصری) | open |
| A14 | med | `ui/xray/XrayServerList.kt:363-385` | جستجوی بدون نتیجه در تب Xray صفحهٔ خالی می‌دهد (گروه‌های خالی حذف می‌شوند، هیچ empty state نیست)؛ AWG و Settings دارند | جستجوی عبارت ناموجود | empty state + دکمهٔ پاک‌کردن جستجو، مثل `XrayAwgPage.kt:293-307` | کم | open |
| A15 | low | `ui/xray/XrayScreen.kt:492-545` | شیت rename: فوکوس خودکار/IME action ندارد، اعتبارسنجی فقط خالی‌نبودن است، خطای inline نیست | rename یک اشتراک | FocusRequester + `ImeAction.Done` + خطای inline | کم | open |
| A16 | low | `ui/xray/XrayScreen.kt:474-479`, `XrayHeroCard.kt:1654-1663` | کپی لینک اشتراک/IP بدون پرچم sensitive کلیپ‌بورد (Android 13+) و Toast تکراری لینک | کپی لینک اشتراک | `ClipDescription.EXTRA_IS_SENSITIVE` و حذف Toast روی API≥33 مثل کپی IP | کم | open |
| A17 | med | `ui/xray/XrayHeroCard.kt:1406,1458,1465` | Dynamic Island هنگام اتصال عرض ثابت `272dp×widthScale` دارد؛ در پنجرهٔ باریک (~280–320dp) با padding و chevron جا نمی‌شود و متن فشرده/بریده می‌شود | split باریک یا فولد بسته، متصل | عرض `min(272dp, available)` و حذف chevron/ثانویه در باریک | کم–متوسط | open |
| A18 | low | `ui/xray/XrayAwgPage.kt:127-129,168-177` | AWG با `collectAsState` (نه lifecycle) و تیکر ۱ثانیه‌ای؛ در پس‌زمینه هم جمع‌آوری/تیک ادامه دارد | تب AWG، اپ را پس‌زمینه کن | `collectAsStateWithLifecycle` و توقف تیکر در STOPPED | کم | open |
| A19 | med | `ui/xray/XrayAwgPage.kt:180-197` | تلاش مجدد IP خروجی AWG بی‌نهایت است (backoff تا 10s، بدون سقف)؛ اگر سرویس IP بسته باشد درخواست شبکه همیشگی می‌شود | تونل full، IP API مسدود | سقف تلاش/زمان و دکمهٔ تلاش دستی در details | کم | open |
| A20 | low | `ui/xray/XrayAwgPage.kt:309` در برابر `XrayScreen.kt:406-408,443-446` | شیت افزودن AWG از خود صفحه `maxHeight=480.dp` ثابت می‌گیرد ولی از هدر سقف محاسبه‌شدهٔ پنجره؛ در compact کوتاه ناهماهنگ/بلندتر از پنجره | compact ‏360×300، + در تب AWG در برابر هدر | همان `maxSheetHeight` محاسبه‌شده را پاس بده | کم | open |
| A21 | low | `ui/xray/XrayAwgPage.kt:353-377` | دکمهٔ ⋯ هدر AWG برچسب «Ping all» دارد ولی منو باز می‌کند؛ chevron باز/بسته هیچ برچسبی ندارد | TalkBack روی هدر AWG | ⋯ ← `xray_more_actions`؛ chevron ← `xray_expand/collapse_servers` | خیلی کم | fixed (unverified) |
| A22 | low | `ui/xray/XrayAwgPage.kt:388-418,474-503` | ردیف AWG endpoint ‏IP:port را در زیرعنوان نشان می‌دهد و ping فقط رنگ/«…» است (semantics ندارد) | لیست AWG در مکان عمومی؛ TalkBack | پنهان‌کردن endpoint یا گزینهٔ حریم خصوصی؛ برچسب ping | کم | ask |
| A23 | med | `ui/xray/XrayMenuPage.kt:100,107-145` | Menu در تبلت portrait تک‌ستونهٔ تمام‌عرض است (دو-ستونه فقط wide-landscape) و سقف عرض ندارد | تبلت portrait، تب Menu | سقف عرض یا دو-ستونه در expanded (جزء A6/A7) | متوسط | fixed (unverified) |
| A24 | low | `ui/settings/SettingsActivity.kt:117-127,133` | Settings جستجوی خالی دارد ولی staged-compose با `remember` است (چرخش/بازسازی دوباره مرحله‌ای و پرش) و سقف عرض فقط wide-landscape | چرخش در تب Settings تبلت | `rememberSaveable` برای stage؛ سقف عرض در expanded | کم | open (width cap done) |
| A25 | med | `ui/xray/XrayScreen.kt:720-721` (`if (groups.isNotEmpty())`) | **empty state:** بدون هیچ گروه/سروری، ناحیهٔ لیست کاملاً خالی است؛ نه پیام، نه CTA افزودن/واردکردن (AUDIT: «fix safe A25») | نصب تازه / حذف همهٔ اشتراک‌ها | empty state با دکمهٔ Import/Add (همان `showImportMenu`) | کم | fixed (unverified) |
| A26 | med | `ui/xray/XrayTabs.kt:35-38`, `XrayScreen.kt:617-619` | تب شروع همیشه Xray است حتی با `startOnAwg`؛ Back از AWG به Xray می‌رود نه خروج، و saver فقط current را نگه می‌دارد | شروع قفل‌شده روی AWG، Back | start = تب اولیهٔ واقعی | کم | ask |
| A27 | low | `ui/xray/XrayScreen.kt:685-719,795-848` | تب Xray همیشه compose می‌ماند و هنگام fade هر دو تب در درخت semantics/لمس‌اند؛ محتوای مخفی ممکن است فوکوس بگیرد | TalkBack هنگام تعویض تب | `clearAndSetSemantics`/غیرفعال‌کردن تب مخفی بعد از fade | متوسط | open |
| A28 | low | `ui/xray/XrayMiniConnectBar.kt:101-107`, `XrayScreen.kt:940-943` | دکمهٔ شناور Connect عرض ثابت 168dp؛ برچسب فارسی بلند/fontScale بزرگ جا نمی‌شود؛ کامنت «شیت‌ها پنجرهٔ جدا هستند» برای GlassSheet درون‌پنجره‌ای نادرست است | compact، فونت بزرگ، اسکرول تا hero ناپدید شود | عرض wrap با سقف؛ اصلاح کامنت/ترتیب لایه | کم | open |
| A29 | low | `ui/xray/XrayHeroCard.kt:613-700,860` و `XrayMiniConnectBar.kt:57-86` | نگاشت وضعیت hero در سه جا تکرار شده (کارت، mini، AWG)؛ خطر واگرایی برچسب/رنگ | تغییر یک وضعیت و مقایسهٔ سه سطح | استخراج mapping مشترک | کم (refactor) | open |
| A30 | med | `ui/xray/XrayScreen.kt:550-553` | شیت Details بعد از قطع/اتصال مجدد دوباره ظاهر می‌شد | Details باز، قطع و وصل مجدد | `LaunchedEffect(isRunning)` بستن شیت هنگام قطع (در اسنپ‌شات هست) | کم | fixed |
| A31 | low | `ui/xray/FlagTile.kt:41-78,98,126` | پرچم/کشور فقط از emoji/نام کانفیگ حدس زده می‌شود و برای TalkBack بی‌برچسب است؛ نام گمراه‌کننده = کشور اشتباه در ردیف | کانفیگ با پرچم جعلی | برچسب کشور در semantics ردیف؛ نگه‌داشتن تمایز server/exit مثل details | کم | open |
| A32 | med | `ui/xray/XrayServerList.kt:249-260,388-400` | هر گروه Flow جدا collect می‌کند و `flatItems` با هر تغییر کامل ساخته می‌شود؛ با اشتراک‌های زیاد recomposition/حافظهٔ لیست سنگین می‌شود | چند اشتراک بزرگ، پینگ گروهی | derive/memoize بخش‌ها، محدودکردن collect به گروه‌های باز/قابل‌مشاهده | متوسط | open |
| A33 | low | `ui/xray/XrayChrome.kt:336-350,448-657` | عنوان هدر `softWrap=false` بدون ellipsis؛ نسخهٔ AWG کنار عنوان در باریک/فونت بزرگ سرریز می‌کند | پنجرهٔ 300dp، تب AWG | ellipsis و حذف suffix در باریک | کم | open |
| A34 | low | `ui/xray/XrayGroupMenuSheet.kt:42-152` | منوی گروه: اکشن‌های مخرب (حذف همه/تکراری/نامعتبر/اشتراک) هم‌سطح اکشن‌های عادی‌اند و شمارش فقط در دیالوگ بعدی دیده می‌شود | ⋯ یک گروه بزرگ | جداسازی بصری danger + شمارش در خود ردیف | کم | ask |
| A35 | med | `ui/xray/HeroConnectButton.kt:110-145,312-404` | دکمهٔ Connect نقش Switch دارد ولی رفتارش دکمه/لغو عملیات است؛ TalkBack «switch, on/off» می‌گوید در حالی که حالت‌های connecting/testing هم هست | TalkBack روی Connect | Role.Button + stateDescription کامل (یا نگه‌داشتن Switch با تصمیم آگاهانه) | کم | ask |
| A36 | low | `ui/xray/XrayHeroPreview.kt:41-48,255-276` | پیش‌نمایش‌ها فقط چند اندازهٔ ثابت‌اند؛ ماتریس split/fold/fontScale2/RTL-compact پوشش ندارد و تست واحدی برای `xrayLayoutModeFor` نیست (تابع pure ولی بی‌تست) | — | تست واحد آستانه‌ها + پیش‌نمایش ماتریسی | کم | open |
| A37 | low | `ui/xray/XraySpringOverscroll.kt:60-212`, `ui/compose/Scrollbar.kt` | overscroll فنری + scrollbar + fade هم‌زمان روی یک لیست؛ در compact کوتاه نشانه‌های اسکرول روی هم می‌افتند و reduced-motion فقط فنر را خاموش می‌کند | compact کوتاه، لیست بلند | یکی‌کردن نشانه‌ها در compact؛ احترام کامل به reduced motion | کم | open |

## B — UI خارج از xray

| ID | severity | file:line | problem | reproduce | proposed fix | risk | status |
|---|---|---|---|---|---|---|---|
| B1 | high | `ui/main/MainActivity.kt:462-475`, `ui/glass/GlassSheetHost.kt:200` | Back سخت‌افزاری شیت‌ها را دور می‌زد و اپ را پس‌زمینه می‌برد | شیت باز، Back | callback دیسپچر به‌جای `onKeyDown`؛ BackHandler هر شیت (در اسنپ‌شات هست) | کم | fixed |
| B2 | high | `ui/glass/GlassSheetHost.kt:188-228,255-301` | **تأییدشده:** GlassSheet درون‌پنجره‌ای modal واقعی نیست: scrim فقط tap می‌گیرد (drag/scroll پشت شیت ممکن است رد شود)، فوکوس/TalkBack پشت شیت قابل پیمایش است، `paneTitle`/traversal-group/dialog semantics ندارد، فوکوس اولیه/بازگشت فوکوس نیست | شیت باز، TalkBack/کیبورد، کشیدن روی scrim | semantics ‏`isTraversalGroup + paneTitle`، بلاک کامل pointer روی scrim، فوکوس اولیه و بازگشت فوکوس، مخفی‌کردن semantics پس‌زمینه | متوسط | fixed (unverified) |
| B3 | high | `ui/awg/AwgEditActivity.kt:236-243,261-267` | حذف تونل AWG تأیید نمی‌خواست | حذف تونل در ویرایشگر | `DeleteConfirmDialog` + `confirm_delete_tunnel` en/fa (در اسنپ‌شات هست) | کم | fixed |
| B4 | med | `ui/awg/AwgListActivity.kt` در برابر `ui/xray/XrayAwgPage.kt`; `MainActivity.kt:202,230,311` | دو سطح AWG موازی (اکتیویتی مستقل و تب) با رفتار/برچسب متفاوت؛ مسیر legacy هنوز به اکتیویتی می‌رود | مقایسهٔ تب AWG و AwgListActivity | حذف/یکسان‌سازی سطح مستقل بعد از تصمیم legacy | متوسط | ask |
| B5 | med | `ui/main/MainActivity.kt:78,269-281` (`USE_XRAY_SCREEN=true`) | legacy ‏`ui/main` (MainScreen/pager/pill/drawer…) کامپایل می‌شود ولی دسترس‌ناپذیر است؛ حجم و سردرگمی نگهداری (AUDIT: ask-first ‏D4/B5) | — | حذف بعد از تأیید کاربر و اطمینان از نبود مسیر بازگشت | متوسط | ask |
| B6 | med | `ui/compose/Components.kt:63-166`؛ فراخوان‌ها در همهٔ اکتیویتی‌ها | `AppTopBar(compact=…)` عملاً هیچ‌جا پاس داده نمی‌شود (جز legacy)؛ صفحات فرعی در landscape/split همیشه TopAppBar ‏64dp دارند (AUDIT: «fix safe B6») | landscape در Settings/ویرایشگر | محاسبهٔ compact از ارتفاع پنجره داخل خود AppTopBar | کم | open |
| B7 | low | `ui/apppicker/AppPickerActivity.kt:198-201`, `ui/perappproxy/PerAppProxyActivity.kt:207-210`, `ui/routing/RoutingSettingActivity.kt:282-285` | دکمهٔ ⋯ بدون/با برچسب نادرست برای TalkBack | TalkBack روی ⋯ این سه صفحه | `xray_more_actions` (در اسنپ‌شات هست) | خیلی کم | fixed |
| B8 | low | `ui/ScannerActivity.kt:186,206,216`, `ui/main/MainTopBar.kt:95,102,123,131`, `ui/server/ServerProxyChainActivity.kt:369`, `ui/glass/GlassNavBar.kt:71-76` | برچسب/متن انگلیسی hardcode: «stop/start scan/Torch/select image/Back/Menu/Add/More/Remove» و برچسب‌های ناوبری «Menu/Settings» که در UI فارسی هم انگلیسی دیده می‌شوند | زبان فارسی، ناوبری پایین و اسکنر | رشته‌های en/fa؛ ناوبری از `stringResource` | خیلی کم | open (partial) |
| B9 | med | `ui/subscription/SubEditActivity.kt:88-108`, `ui/routing/RoutingEditActivity.kt:88-96`, `ui/userasset/UserAssetUrlActivity.kt:110-124`, `ui/server/ServerCustomConfigActivity.kt:116-138` | اعتبارسنجی فرم فقط Toast است؛ خطای inline، فوکوس روی فیلد خطادار و غیرفعال‌شدن Save نیست | ذخیرهٔ فرم ناقص در ویرایشگرها | `isError` + supportingText + فوکوس اولین خطا | کم–متوسط | open |
| B10 | med | ویرایشگرها: `ui/server/BaseServerActivity.kt`, `ui/awg/AwgEditActivity.kt`, `ui/subscription/SubEditActivity.kt` (هیچ BackHandler/unsaved نیست) | خروج با تغییرات ذخیره‌نشده بدون هشدار همه را دور می‌اندازد | ویرایش، Back | dirty-check + دیالوگ discard | متوسط | ask |
| B11 | med | `ui/compose/Components.kt:84` | جستجوی AppTopBar با Back بسته نمی‌شد و از صفحه بیرون می‌رفت | جستجو در صفحهٔ فرعی، Back | `BackHandler(enabled=isSearchActive)` (در اسنپ‌شات هست) | کم | fixed |
| B12 | med | `AndroidManifest.xml:78-369` (فقط MainActivity ‏configChanges/resizeable دارد)؛ `ui/backup/BackupActivity.kt:206-208,331-334`, `ui/logcat/LogcatActivity.kt:184-186` | اکتیویتی‌های فرعی با چرخش/split بازسازی می‌شوند و وضعیت `remember` (دیالوگ WebDAV و فیلدهایش، جستجوی لاگ) از دست می‌رود؛ فرم‌ها در تبلت تمام‌عرض کش می‌آیند | چرخش هنگام تایپ WebDAV؛ تبلت | `rememberSaveable` فیلدها (رمز با احتیاط) + سقف عرض فرم + resizeable | کم–متوسط | open |
| B13 | med | `ui/ScannerActivity.kt:258-330,333-390` | قاب اسکن ثابت 250dp در پنجرهٔ کوتاه/باریک سرریز می‌کند؛ کل صفحهٔ idle قابل‌تپ بدون نقش/برچسب است و دکمهٔ شروع Role ندارد؛ وضعیت torch اعلام نمی‌شود | split ‏300×300؛ TalkBack | اندازهٔ قاب از `min(w,h)`؛ نقش/برچسب و stateDescription | کم | open |
| B14 | low | `ui/backup/BackupActivity.kt:331-381` | رمز WebDAV دکمهٔ نمایش ندارد، فیلدها saveable نیستند و اعتبارسنجی URL/خالی قبل از ذخیره نیست | تایپ رمز اشتباه، چرخش | show/hide + اعتبارسنجی inline | کم | open |
| B15 | med | `ui/logcat/LogcatActivity.kt:220-224,252-260,296-304,318-353` | ⋯ لاگ برچسب «Logcat» دارد نه «گزینه‌های بیشتر»؛ پاک‌کردن لاگ تأیید نمی‌خواهد؛ کپی با long-press بدون برچسب/بازخورد؛ کلید آیتم index است | TalkBack؛ پاک‌کردن اشتباهی | برچسب درست، تأیید clear، `onLongClickLabel`، کلید پایدار | کم | open (label fixed) |
| B16 | low | `ui/checkupdate/CheckUpdateActivity.kt:117-130` | دیالوگ به‌روزرسانی بعد از «Update now» بسته نمی‌شود (همان الگوی A2) و `updateResult!!` دارد | تأیید به‌روزرسانی | `dismissUpdateDialog()` قبل از `openUri`؛ حذف `!!` | خیلی کم | fixed (unverified) |
| B17 | low | `ui/AboutActivity.kt:66-203` | About در تبلت/landscape تمام‌عرض و دیالوگ OSS وضعیتش saveable نیست | تبلت، چرخش با دیالوگ باز | سقف عرض + rememberSaveable | کم | open |
| B18 | med | `ui/apppicker/AppPickerActivity.kt:157-201`, `ui/perappproxy/PerAppProxyActivity.kt:181-210` | انتخاب اپ: وضعیت انتخاب/جستجو و empty state ناهماهنگ با بقیهٔ لیست‌ها؛ ردیف و checkbox هر دو فوکوس‌پذیرند | TalkBack در Per-app proxy | semantics ادغام‌شدهٔ ردیف + empty state جستجو | کم–متوسط | open |
| B19 | low | `ui/routing/RoutingSettingActivity.kt:348`, `ui/subscription/SubSettingActivity.kt:261`, `ui/userasset/UserAssetActivity.kt:342` | empty state فقط برای جستجو هست، برای لیست واقعاً خالی نیست (برعکس A25 در xray) | حذف همهٔ قوانین/اشتراک‌ها | empty state + CTA افزودن | کم | open |
| B20 | low | `ui/compose/SettingsItem.kt:380-445` (`FormSwitchRow`) و ردیف‌های switch تنظیمات | ردیف toggleable و Switch داخلی هر دو در درخت semantics‌اند؛ فوکوس/اعلام تکراری | TalkBack روی ردیف switch | `clearAndSetSemantics` روی Switch داخلی یا برعکس | کم | open |
| B21 | low | `ui/compose/Dialog.kt:395-435,455-620` | QR در شیت تبلت مربع تمام‌عرض (تا 640dp) می‌شود و دکمهٔ بستن زیر fold می‌رود؛ کلید گزینه‌های SelectList index است | QR روی تبلت/landscape | سقف اندازهٔ QR از ارتفاع پنجره؛ کلید پایدار | کم | open |
| B22 | med | `ui/glass/GlassNavBar.kt:71-76,203-211,238-323` | برچسب ناوبری hardcode انگلیسی؛ rail فشرده آیتم 40dp (زیر 48) و فقط آیکن است؛ Prismal و Flat رفتار semantics متفاوت دارند (Role.Tab فقط در Flat) | فارسی + compact + API24 در برابر جدید | رشته‌ها، حداقل 48dp، یکسان‌سازی semantics | کم–متوسط | open |
| B23 | low | `ui/glass/GlassPalette.kt:36-55`, `ui/compose/Theme.kt:159` | متن muted ‏11–12sp روی شیشهٔ نیمه‌شفاف در نور زیاد کنتراست مرزی دارد؛ `collectAsState` تم بدون lifecycle | حالت روشن، بیرون از خانه | بررسی کنتراست AA برای متن کوچک؛ lifecycle-aware | کم | open |
| B24 | low | `ui/glass/GlassStatePreviewActivity.kt`, `GlassStatePreviewScreen.kt:96-102` | صفحهٔ پیش‌نمایش توسعه‌ای در کد محصول مانده (در مانیفست نیست ولی کامپایل می‌شود) با متن hardcode | — | انتقال به debug source set یا حذف | کم | ask |

## اصلاحات کم‌ریسک UI که همین حالا امن‌اند (ویرایش دقیق)

هیچ‌کدام رفتار اتصال/ذخیره‌سازی را عوض نمی‌کنند؛ فقط برچسب، Back جستجو، بستن
دیالوگ و سقف ارتفاع شیت‌اند. اعمال نشده‌اند (تسک: بدون تغییر کد).

### ۱) A4 — Back جستجو در تب‌های Xray (`ui/xray/XrayScreen.kt`، کنار خط ۶۱۹)

```kotlin
BackHandler(enabled = tabs.canGoBack) { tabs.back() }
// جدید:
BackHandler(enabled = showSearch || showAwgSearch || showSettingsSearch) {
    when {
        showSearch -> { searchQuery = ""; onAction(MainAction.Search("")); showSearch = false }
        showAwgSearch -> { awgQuery = ""; showAwgSearch = false }
        else -> { settingsQuery = ""; showSettingsSearch = false }
    }
}
```
ترتیب مهم است: این BackHandler باید **بعد** از BackHandler تب‌ها ثبت شود تا اول اجرا شود.

### ۲) A9 + A21 + B8 + B15 — برچسب‌های hardcode با رشته‌های موجود

`ui/xray/XrayChrome.kt`: ‏`"Add"` ‏(428, 642) ← `stringResource(R.string.xray_add)`؛
`"More"` ‏(434) ← `R.string.xray_more_actions`؛ `"Update subscription"` ‏(629, 785) ←
`R.string.xray_update_subscription`؛ `"Select subscription"` ‏(856) ←
`R.string.xray_select_subscription`. ‏`ui/xray/XrayAwgPage.kt:354`:
`stringResource(R.string.xray_ping_all)` ← `stringResource(R.string.xray_more_actions)` و
خط ۳۶۵ `Icons.Filled.KeyboardArrowRight, null` ←
`stringResource(if (expanded) R.string.xray_collapse_servers else R.string.xray_expand_servers)`.
‏`ui/logcat/LogcatActivity.kt:222`: `R.string.title_logcat` ← `R.string.xray_more_actions`.
‏`ui/main/MainTopBar.kt:95,102,123,131`: ‏`"Back"` ← `R.string.ui_back`، `"Add"` ←
`R.string.xray_add`، `"Menu"/"More"` ← `R.string.xray_more_actions`.
برای بقیه («Close search», «Clear search», «Loading», «Ping failed», «Pinned»,
«Torch», «Remove») رشتهٔ جدید لازم است؛ en/fa پیشنهادی:
`xray_close_search` = "Close search"/«بستن جستجو»، `xray_clear_search` =
"Clear search"/«پاک کردن جستجو»، `xray_loading` = "Loading"/«در حال بارگذاری»،
`xray_pinned` = "Pinned"/«سنجاق‌شده» (`xray_ping_failed` از قبل هست ولی متن آن
«Failed, tap to retry» است و برای برچسب ردیف مناسب نیست).

### ۳) B16 — بستن دیالوگ به‌روزرسانی (`ui/checkupdate/CheckUpdateActivity.kt:117-130`)

```kotlin
if (showUpdateDialog && updateResult != null) {
    val result = updateResult   // حذف !!
    ConfirmDialog(
        // …
        onConfirm = {
            viewModel.dismissUpdateDialog()
            result.downloadUrl?.let { Utils.openUri(context, it) }
        },
```

### ۴) A20 — سقف ارتفاع شیت AWG (`ui/xray/XrayAwgPage.kt:309`)

`AwgAddSheet(maxHeight = 480.dp, …)` را با همان فرمول `XrayScreen.kt:406-408`
جایگزین کن (ارتفاع پنجره منهای insets منهای ۲۰dp، ضرب در `SHEET_MAX_HEIGHT_FRACTION`)؛
یا بهتر: `SheetBoundedScroll` داخل خود `AwgAddSheet` و حذف پارامتر `maxHeight`.

### ۵) A14 + A25 — empty state (بدون رشتهٔ جدید برای جستجو)

در `XraySectionedServerPage` وقتی `searching && flatItems.none { it is SectionItem.ServerRow }`
یک آیتم با متن موجود `R.string.ui_no_matching_subscription` و دکمهٔ پاک‌کردن
(نیازمند پاس‌دادن `onClearSearch` از XrayScreen)؛ و در `XrayScreen.kt:720`
شاخهٔ `else` برای `groups.isEmpty()` با CTA ‏`showImportMenu = true`
(متن CTA از رشته‌های import موجود؛ متن پیام نیازمند رشتهٔ جدید en/fa است).

### ۶) B6 — compact خودکار AppTopBar (`ui/compose/Components.kt:84-86`)

```kotlin
val windowHeightDp = with(LocalDensity.current) {
    LocalWindowInfo.current.containerSize.height.toDp()
}
val effectiveCompact = compact || windowHeightDp < 500.dp
if (effectiveCompact) { CompactTopBar(…) } else { TopAppBar(…) }
```
(آستانهٔ 500dp همان `isCompactHeight` در legacy ‏`MainScreen.kt:91` است؛ با A6 باید
در ماتریس نهایی یکدست شود.)

## جمع‌بندی وضعیت

- fixed ‏(۷): A2, A3, A30, B1, B3, B7, B11 — طبق AUDIT روی شاخهٔ audit، کامپایل/دستگاه تأیید نشده.
- open تأییدشده: B2 (modality شیت)، A6/A7 (responsive — هدف اصلی).
- ask ‏(۹): A1, A22, A26, A34, A35, B4, B5, B10, B24 (B5/B4 حذف legacy).
- بقیه open و عمدتاً کم‌ریسک‌اند؛ امن‌ترین شروع: بخش «اصلاحات کم‌ریسک» بالا.


---

# یافته‌های C — غیر-UI / چرخهٔ عمر VPN / امنیت (بازسازی از کد، بدون تغییر کد)

- مبنا: اسنپ‌شات `~/workspace/v2saraz-audit/repo` روی `2a0e9c2`؛ خلاصهٔ `AUDIT.md` فقط می‌گوید «C1-C10 = connection/VPN/routing races، ask-first» و جزئیات تک‌تک را ندارد. پس شماره‌گذاری C1–C10 زیر **بازسازی از خواندن کد** است، نه نقل‌قول از گزارش قبلی؛ ممکن است با شماره‌گذاری داخلی قبلی یکی نباشد.
- هیچ کدی تغییر نکرد. همهٔ موارد «ask-first / اصلاح‌نشده»‌اند و روی دستگاه بازتولید نشده‌اند (استدلال ایستا از کد).
- مسیرها نسبت به `V2rayNG/` هستند.

## جدول خلاصه

| ID | شدت | فایل:خط | مشکل | بازتولید (خلاصه) | ریسک | وضعیت |
|---|---|---|---|---|---|---|
| C1 | بالا | `util/Utils.kt:465-469` + ۴ محل ثبت | receiverهای داخلی روی Android 13+ با `RECEIVER_EXPORTED` ثبت می‌شوند | اپ دیگر broadcast با action سرویس و `key=4/5` می‌فرستد | هر اپی VPN را قطع/ری‌استارت می‌کند، وضعیت جعلی به UI/AWG | ask-first، اصلاح‌نشده |
| C2 | بالا | `AndroidManifest.xml:289-346`، `receiver/WidgetProvider.kt:79-95`، `receiver/TaskerReceiver.kt:20-38` | Widget و Tasker exported و بدون permission | اپ دیگر `…action.widget.click` یا `FIRE_SETTING`+bundle می‌فرستد | روشن/خاموش‌کردن VPN و انتخاب سرور توسط اپ دیگر | ask-first |
| C3 | متوسط-بالا | `ui/UrlSchemeActivity.kt:24-84`، `AndroidManifest.xml:174-192` | ایمپورت بی‌تأیید از لینک/SEND + لاگ کامل URL کانفیگ | سایت/اپ لینک `v2rayng://install-sub?url=…` باز می‌کند | افزودن اشتراک/کانفیگ ناخواسته، نشت credential در logcat | ask-first |
| C4 | بالا | `handler/AwgTunnelManager.kt:159-175`، `core/LauncherManager.kt:59-62` | رفتن Xray→AWG: stop فقط broadcast ناهمگام است، بعد AWG بلافاصله بالا می‌آید | Xray وصل، AWG را وصل کن | revoke شدن TUN، وضعیت/نوتیفیکیشن متناقض، قطعی یا نشت لحظه‌ای | ask-first |
| C5 | بالا | `core/LauncherManager.kt:108-118`، `awg/AwgBackendManager.kt:97-109` | رفتن AWG→Xray: `stopAll` در coroutine جدا و بدون انتظار؛ وضعیت AWG فقط حافظهٔ پروسس جاری | AWG وصل، از QS/ویجت/Tasker (پروسس daemon) Xray را روشن کن | دو VPN رقیب، کشته‌شدن یکی، UI فکر می‌کند دیگری وصل است | ask-first |
| C6 | بالا | `core/LauncherManager.kt:59-62`، `core/CoreServiceManager.kt:227-237` | stop فقط broadcast است؛ قبل از ثبت receiver گم می‌شود | وصل‌شو، در فاصلهٔ راه‌اندازی سرویس Cancel/Stop بزن | اتصال برخلاف دستور کاربر برقرار می‌ماند | ask-first |
| C7 | متوسط-بالا | `ui/main/MainActivity.kt:368-380`، `core/CoreServiceManager.kt:468-480,919-924` | restart با تأخیر ثابت ۵۰۰ms در برابر stop ناهمگامِ بی‌سقف؛ `Thread.sleep` روی main | سرور را عوض/ری‌استارت کن وقتی stopLoop کند است | start رد می‌شود و سرویس تازه هم teardown می‌شود؛ ANR/فریز | ask-first |
| C8 | بالا | `core/CoreServiceManager.kt:531-568` | reload: پرچم غیراتمیک، نبود چک stop بعد از `launchCore`، گم‌شدن handover دوم | حین reload شبکه عوض شود یا کاربر Stop بزند | core بعد از Stop زنده می‌شود؛ reload لازم انجام نمی‌شود | ask-first |
| C9 | بالا | `service/CoreVpnService.kt:77-103,169-195` | start سیستمی قفل را بی‌قید باز می‌کند و TUN قدیم را قبل از establish جدید می‌بندد | always-on/restart سیستمی حین اتصال، یا establish ناموفق | پنجرهٔ نشت ترافیک مستقیم، fd کهنه برای reload بعدی | ask-first |
| C10 | متوسط-بالا | `service/CoreVpnService.kt:56-75`، `service/CoreProxyOnlyService.kt:42-45`، `service/CoreRootService.kt:61-75`، `core/CoreServiceManager.kt:80-88` | مالکیت سرویس/‏`serviceControl` یگانه و بدون نسل (generation)؛ onDestroyها نامتقارن | تعویض mode حین اتصال یا destroy سیستمی سرویس | core یتیم، stop شدن core متعلق به سرویس دیگر، receiver نشت‌کرده | ask-first |
| C20 | متوسط | `handler/MmkvManager.kt:51-59,238-255,291-382` | فقط یادداشت: نبود اتمیسیتی چندکلیدی/چندفایلی MMKV | — | ناسازگاری فهرست/پروفایل/انتخاب پس از کرش یا رقابت پروسس‌ها | فقط یادداشت، دست‌نخورده |
| D9/R8 | — | `app/build.gradle.kts:57-61`، `app/proguard-rules.pro` | فقط یادداشت: `isMinifyEnabled=false`، قوانین خالی | — | حجم/خوانایی APK؛ فعال‌سازی بدون keep-rule ریسک شکست runtime | دست‌نخورده |

## جزئیات C1–C10

### C1 — receiverهای داخلی exported روی Android 13+ (بالا)
`Utils.receiverFlags()` برعکسِ نیاز داخلی است: SDK≥33 ⇒ `RECEIVER_EXPORTED`، پایین‌تر `NOT_EXPORTED`. چهار مصرف‌کننده همه داخلی‌اند: `CoreServiceManager.kt:234` (action سرویس + screen/power)، `AwgTunnelManager.kt:95-100` (stop/restart AWG)، `QSTileService.kt:57` و `MainRepository.kt:111-115` (action اکتیویتی). `MessageHelper.sendMsg` مقصد را با `intent.package` محدود می‌کند، ولی این جلوی **فرستندهٔ** دیگر را نمی‌گیرد؛ receiver exported یعنی هر اپی می‌تواند همان action را با `key` دلخواه بفرستد (کلیدها در `AppConfig.kt:203-232` ثابت و قابل حدس‌اند). در `ReceiveMessageHandler` (`CoreServiceManager.kt:895-955`) هیچ بررسی فرستنده‌ای نیست.
- بازتولید: Xray وصل؛ از اپ تست دیگری broadcast با action ‏`<applicationId>.action.service` و `key=4` (STOP) یا `key=5` (RESTART) بفرست؛ یا action ‏`…action.awg_service` با `key=201` و guid تونل؛ یا action اکتیویتی با `key=41` برای جعل «قطع شد» در UI/QS.
- ریسک: قطع/ری‌استارت VPN توسط هر اپ نصب‌شده (DoS و در لحظهٔ قطع، نشت ترافیک به شبکهٔ مستقیم)، جعل وضعیت. برای ابزار ضدسانسور این جدی است.
- اصلاح پیشنهادی: `RECEIVER_NOT_EXPORTED` برای هر چهار مورد (همهٔ فرستنده‌ها خود اپ‌اند؛ PendingIntent نوتیفیکیشن هم با هویت خود اپ ارسال می‌شود). توجه: actionهای سیستمی SCREEN_ON/OFF و POWER_SAVE با NOT_EXPORTED هم می‌رسند (broadcast سیستمی مستثناست). اگر جایی واقعاً فرستندهٔ بیرونی لازم بود، permission امضایی (`signature`) تعریف شود. تست روی دستگاه لازم است، مخصوصاً نوتیفیکیشن stop/restart و QS.

### C2 — Widget و Tasker exported بدون permission (بالا)
در مانیفست `WidgetProvider` (`:289-301`) و `TaskerReceiver` (`:338-346`) ‏`exported=true` و بدون `android:permission`‌اند. `WidgetProvider.onReceive` با action سفارشی `…action.widget.click` toggle می‌کند و action اکتیویتی را هم می‌پذیرد؛ `TaskerReceiver` از bundle بیرونی `switch`+`guid` می‌خواند و `startService(context, guid)` می‌زند (حتی انتخاب سرور را عوض می‌کند). `BootReceiver` exported هست ولی actionهایش (BOOT_COMPLETED و…) protected broadcast سیستمی‌اند و اپ دیگر نمی‌تواند جعلشان کند — آن یکی مشکل نیست.
- بازتولید: اپ دیگر broadcast صریح/ضمنی با action کلیک ویجت بفرستد ⇒ VPN toggle؛ یا `FIRE_SETTING` با bundle ‏`switch=true, guid=Default` ⇒ اتصال؛ با guid واقعی ⇒ اتصال به همان سرور و تغییر انتخاب.
- ریسک: کنترل VPN توسط اپ دیگر، بدون هیچ تأیید کاربر.
- اصلاح پیشنهادی: برای ویجت، کلیک را با PendingIntent صریح به کامپوننت خود اپ محدود و receiver را تا حد ممکن غیرقابل‌جعل کنید (action کلیک را از intent-filter مانیفست بردارید و فقط APPWIDGET_UPDATE بماند؛ PendingIntent صریحِ کامپوننتی به receiver exported هنوز از بیرون قابل ارسال است، پس راه درست: کلیک را به یک Activity/Service غیرexported یا به خود MainActivity با extra بسپارید). برای Tasker، این ذاتاً پروتکل Locale/Tasker است و exported بودن لازم است؛ حداقل: گزینهٔ «اجازهٔ کنترل بیرونی» در تنظیمات با پیش‌فرض خاموش/روشنِ آگاهانه، و مستندسازی. تصمیم محصولی است ⇒ ask-first.

### C3 — ایمپورت بی‌تأیید از UrlScheme و لاگ credential (متوسط-بالا)
`UrlSchemeActivity` exported است (SEND ‏text/plain و VIEW ‏`v2rayng://install-config|install-sub`) و بدون هیچ دیالوگ تأییدی `AngConfigManager.importBatchConfig` را اجرا می‌کند؛ اگر متن URL اشتراک باشد، اشتراک ساخته و `updateConfigViaSubAll()` صدا زده می‌شود (`AngConfigManager.kt:269-275`) یعنی fetch شبکه‌ای هم خودکار است. همچنین URL خام و decodeشده با `LogUtil.i` لاگ می‌شوند (`UrlSchemeActivity.kt:69,77`) و URL اشتراک در `AngConfigManager.kt:671`؛ کانفیگ کامل تولیدشده هم در `CoreServiceManager.kt:265` با `LogUtil.d` لاگ می‌شود (پیش‌فرض سطح لاگ warning است، پس دومی فقط با فعال‌کردن debug؛ ولی دو تای اول info‌اند).
- بازتولید: در مرورگر لینک `v2rayng://install-sub?url=https://attacker/sub` را باز کن (یک لمس) ⇒ اشتراک اضافه و به‌روز می‌شود؛ یا از اپ دیگر متن کانفیگ share کن ⇒ ایمپورت. بعد logcat را ببین: URL کامل با توکن اشتراک هست.
- ریسک: افزودن سرور/اشتراک مهاجم به فهرست (اگر بعداً انتخاب/Auto شود، ترافیک از سرور او می‌رود)، درخواست شبکه به URL دلخواه (SSRF سمت کلاینت، مثلاً آدرس‌های LAN)، نشت credential در لاگِ قابل اشتراک برای پشتیبانی.
- اصلاح پیشنهادی: صفحهٔ تأیید قبل از ایمپورت (نمایش مبدأ/دامنه و تعداد)، حذف لاگ URL/کانفیگ یا ماسک‌کردن، و برای install-sub فقط https. رفتار فعلی ممکن است عمدی و میراث v2rayNG باشد ⇒ ask-first.

### C4 — ترتیب Xray→AWG: stop ناهمگام، start فوری (بالا)
`AwgTunnelManager.connect` (`:159-175`) اول تونل‌های دیگر را await می‌کند، بعد `LauncherManager.stopService(context)` که فقط یک broadcast است (`LauncherManager.kt:59-62`) و بلافاصله `AwgBackendManager.start` را صدا می‌زند. هیچ انتظاری برای teardown واقعی Xray (بستن TUN، stopLoop ناهمگام در `CoreServiceManager.kt:468-480`) نیست و هیچ قفل/صف مشترکی بین دو مسیر وجود ندارد؛ connect/disconnect هم mutex ندارند (دابل‌تپ دو تونل، یا restart نوتیفیکیشن هم‌زمان با connect دستی).
- بازتولید: Xray وصل (VPN mode)؛ تونل AWG را وصل کن؛ چند بار تکرار و لاگ/آیکون VPN/نوتیفیکیشن‌ها را ببین. حالت بدتر: حین connect AWG، از QS دوباره Xray را روشن کن.
- ریسک: establish دوم، اولی را revoke می‌کند (`onRevoke` ⇒ `stopAllService`) ولی ترتیب رسیدن stop broadcast و revoke نامعین است؛ نتیجه می‌تواند TUN بسته با UI «متصل»، نوتیفیکیشن اشتباه، یا پنجره‌ای باشد که هیچ TUNی بالا نیست و ترافیک مستقیم می‌رود.
- اصلاح پیشنهادی: یک «هماهنگ‌کنندهٔ اتصال» یگانه با Mutex و وضعیت نسل‌دار: stop طرف مقابل را await کن (با timeout و تأیید از وضعیت واقعی، نه broadcast)، بعد start. تا آن موقع حداقل در connect، پس از stop، منتظر `!CoreServiceManager.isRunning()`/بسته‌شدن سرویس بمان — ولی این در پروسس UI قابل اتکا نیست (C5)، پس راه درست IPC/وضعیت مشترک است.

### C5 — ترتیب AWG→Xray: stopAll بدون انتظار + نابینایی بین‌پروسسی (بالا)
`LauncherManager.startContextService` (`:108-118`) اگر `isAnyTunnelUp()` بود، `stopAll` را در `CoroutineScope(IO).launch` جدا می‌اندازد و **بدون انتظار** `startForegroundService` Xray را می‌زند. بدتر: `AwgBackendManager.handles` حافظهٔ پروسس جاری است (`AwgBackendManager.kt:40-41,109`)؛ AWG از UI (پروسس اصلی) بالا می‌آید، ولی QS tile، ویجت و Tasker در پروسس `:RunSoLibV2RayDaemon`‌اند (مانیفست `:296,320,341`) و آنجا handles خالی است ⇒ `isAnyTunnelUp()=false` و اصلاً تلاشی برای بستن AWG نمی‌شود. برعکس، بستن Xray از AWG هم به broadcast وابسته است (C4).
- بازتولید: AWG را از داخل اپ وصل کن؛ اپ را ببند؛ از QS tile یا ویجت Xray را روشن کن. یا از داخل اپ (پروسس اصلی) Xray را روشن کن و سرعت بسته‌شدن AWG را با establish Xray مقایسه کن.
- ریسک: دو VpnService رقیب؛ سیستم یکی را revoke می‌کند و برنده به شانس زمان‌بندی است؛ `_activeGuid`/نوتیفیکیشن AWG ممکن است «متصل» بماند درحالی‌که TUN مرده، یا برعکس.
- اصلاح پیشنهادی: وضعیت AWG را در منبع مشترک بین‌پروسسی نگه دارید (مثلاً MMKV multi-process که برای تونل‌ها هست، یا پرس‌وجو از backend در همان پروسسی که مالک آن است) و start Xray را بعد از تأیید DOWN شدن AWG انجام دهید؛ همان هماهنگ‌کنندهٔ C4.

### C6 — گم‌شدن Stop قبل از ثبت receiver (بالا)
تنها مسیر stop، broadcast است (`LauncherManager.stopService`). receiver سرویس تازه در `doStartCoreLoop` ثبت می‌شود (`CoreServiceManager.kt:234`)، یعنی بعد از ساخته‌شدن سرویس، `setupVpnService`، establish و runTun2socks. اگر کاربر در این فاصله Cancel/Stop بزند (دکمهٔ لغو اتصال در `MainActivity.cancelConnecting`)، broadcast به هیچ‌کس نمی‌رسد و start ادامه پیدا می‌کند؛ کامنت کد فرض می‌کند «coreای که کمی بعد running شود باز هم stop را می‌گیرد» ولی اگر broadcast قبل از ثبت receiver رسیده باشد، نمی‌گیرد. همین‌طور اگر سرویس اصلاً بالا نیامده باشد، stop هیچ اثری ندارد و start بعدیِ در صف (مثلاً restart با تأخیر) آن را خنثی نمی‌کند.
- بازتولید: سروری با راه‌اندازی کند (Auto با sweep، یا شبکهٔ کند)؛ Connect و بلافاصله Cancel؛ یا Connect از QS و فوری Stop از نوتیفیکیشن/UI.
- ریسک: VPN برخلاف دستور صریح کاربر وصل می‌ماند؛ در سناریوی «قطع کن چون شبکه ناامن است» مهم است.
- اصلاح پیشنهادی: stop باید علاوه بر broadcast، `stopService(intent)` صریح به هر سه سرویس هم بزند و/یا یک پرچم «لغو نسل N» در MMKV/حافظهٔ مشترک باشد که start قبل از launchCore و بعد از آن چک کند (مشابه `stopRequested` ولی بین‌پروسسی و قبل از ثبت receiver هم معتبر).

### C7 — Restart با خواب ثابت ۵۰۰ms در برابر stop بی‌سقف (متوسط-بالا)
دو مسیر restart هر دو حدسی‌اند: UI ‏`stopService` + `delay(500)` + start (`MainActivity.kt:368-380`، همین مسیر برای تعویض سرور در `:457`) و نوتیفیکیشن: `stopService(); Thread.sleep(500); startService()` داخل `onReceive` روی main thread پروسس daemon (`CoreServiceManager.kt:919-924`). ولی `stopLoop` ناهمگام و بدون سقف زمانی است؛ اگر بعد از ۵۰۰ms هنوز `isStopping` باشد، `startCoreLoop` ‏false برمی‌گرداند (`:199-212`) و `CoreVpnService.startService` در پاسخ `stopAllService()` می‌زند (`CoreVpnService.kt:112-116`) یعنی TUN تازه را هم می‌بندد و restart کاملاً شکست می‌خورد (کاربر آفلاین می‌ماند). `Thread.sleep` در receiver هم main را ۵۰۰ms فریز می‌کند.
- بازتولید: تعویض سرور/restart مکرر، مخصوصاً Auto سنگین یا دستگاه کند؛ گاهی اتصال برنمی‌گردد و باید دستی وصل شد.
- ریسک: قطعی کامل بعد از تعویض سرور، فریز UI/daemon.
- اصلاح پیشنهادی: restart به‌صورت عملیات یگانه در سمت سرویس با انتظار واقعی پایان stop (deferred/‏callback از stopLoop) و بدون sleep؛ یا reload درجا (همان `reloadCore`) به‌جای stop/start کامل برای تعویض سرور.

### C8 — Raceهای reload (handover شبکه / Auto) (بالا)
`reloadCore` (`CoreServiceManager.kt:531-568`): (۱) چک‌وسِت `isReloading` اتمیک نیست و دو فراخوان از دو نخ (NetworkMonitor روی IO، `AutoRuntime.reloadForAuto`) می‌توانند هر دو وارد شوند و هم‌زمان `stopLoop`/`launchCore` بزنند. (۲) `stopRequested` فقط **قبل** از `launchCore` چک می‌شود؛ اگر Stop حین `launchCore` (ساخت کانفیگ/Auto sweep که می‌تواند ثانیه‌ها طول بکشد) برسد، `stopCoreLoop` چون core در آن لحظه running نیست stop ناهمگام هم نمی‌اندازد، بعد launch تمام می‌شود و core برخلاف Stop بالا می‌ماند (سرویس شاید stopSelf شده باشد ⇒ core یتیم با TUN بسته یا باز، بسته به زمان‌بندی). (۳) handover دومی که حین reload برسد با `return false` دور ریخته می‌شود و «pending» نمی‌ماند؛ اگر شبکه دوباره عوض شده باشد، کانفیگ با DNS/آدرس شبکهٔ قبلی می‌ماند. (۴) در شکست reload، `stopService` صدا زده می‌شود ولی اگر `stopRequested` باشد هیچ‌کس سرویس/TUN را تمیز نمی‌کند.
- بازتولید: حین اتصال Wi‑Fi↔داده جابه‌جا شو و هم‌زمان Stop بزن؛ یا دو handover پشت سر هم (روشن/خاموش سریع Wi‑Fi).
- ریسک: زنده‌شدن اتصال بعد از Stop، اتصال مرده بعد از handover، دو launch هم‌زمان روی یک coreController.
- اصلاح پیشنهادی: Mutex/صف تک‌نخی برای همهٔ عملیات core (start/stop/reload)، چک نسل/‏stop بعد از launch و بلافاصله stop در صورت لغو، و پرچم pendingReload برای handover گم‌شده.

### C9 — CoreVpnService: بازکردن قفل سیستمی و بستن TUN قبل از establish (بالا)
در `onStartCommand` (`CoreVpnService.kt:77-103`) هر intent نال یا `SERVICE_INTERFACE` قفل start را بی‌قید باز می‌کند، حتی اگر جلسهٔ سالم در حال اجراست؛ بعد `setupVpnService` دوباره اجرا می‌شود و در `configureVpnService` (`:169-195`) اول interface قدیم بسته می‌شود، بعد `builder.establish()!!`. اگر establish نال/خطا بدهد، TUN قبلی از دست رفته و `stopAllService` صدا زده می‌شود. اگر موفق شود ولی core از قبل running باشد، `startCoreLoop` duplicate را true برمی‌گرداند و `currentVpnInterface` همان fd قدیمِ بسته‌شده می‌ماند ⇒ reload بعدی (`reloadCore` با `currentVpnInterface`) core را با fd مرده بالا می‌آورد. بین بستن TUN قدیم و establish/start جدید هم پنجره‌ای هست که ترافیک مستقیم می‌رود (برخلاف reload که TUN را نگه می‌دارد و فقط blackhole می‌شود). `stopAllService` هم tun2socks را قبل از core می‌بندد و interface را فقط ۱۰۰ms بعد از stopSelf می‌بندد، درحالی‌که stopLoop ناهمگام ممکن است هنوز با fd کار کند (`:320-360`).
- بازتولید: always-on VPN روشن؛ حین اتصال، سرویس را از تنظیمات سیستم/‏restart سیستمی دوباره trigger کن؛ یا per-app proxy با پکیج حذف‌شده/پارامتر نامعتبر که establish را fail کند. نشت را با ترافیک پیوسته و مشاهدهٔ IP خروجی در لحظهٔ تعویض می‌شود دید.
- ریسک: نشت لحظه‌ای IP واقعی، قطع کامل در establish ناموفق، reload خراب با fd کهنه.
- اصلاح پیشنهادی: اگر core running و intent سیستمی است، فقط وضعیت را بازاعلام کن و TUN را دست نزن؛ establish جدید را قبل از بستن قدیم بگیر (الگوی استاندارد VpnService: establish، بعد بستن قبلی) و `currentVpnInterface` را هم‌زمان به‌روز کن؛ بستن interface را به پایان واقعی stopLoop گره بزن، نه خواب ۱۰۰ms.

### C10 — مالکیت سرویس و onDestroy نامتقارن (متوسط-بالا)
`CoreServiceManager.serviceControl` یک `SoftReference` یگانه است که هر سه سرویس در `onCreate` بازنویسی‌اش می‌کنند (`CoreServiceManager.kt:80-88`) و هیچ‌کس در onDestroy پاکش نمی‌کند؛ نسل/مالک مشخص نیست. `CoreProxyOnlyService.onDestroy` و `CoreRootService.onDestroy` بی‌قید `stopCoreLoop()` می‌زنند، ولی `CoreVpnService.onDestroy` اصلاً core/tun2socks/Auto/trafficMonitor را متوقف نمی‌کند و فقط اگر `isRunning` باشد interface را می‌بندد. تعویض mode حین اتصال (VPN→proxy/root یا برعکس) سرویس دوم را بالا می‌آورد، `startCoreLoop` duplicate=true می‌دهد، هر دو foreground می‌مانند و stop یکی می‌تواند core دیگری را بکشد یا برعکس core بدون سرویس مالک بماند؛ receiver ثبت‌شده روی سرویس مرده هم unregister نمی‌شود مگر از مسیر stopCoreLoop.
- بازتولید: VPN وصل؛ mode را در تنظیمات عوض کن و دوباره Connect بزن؛ بعد Stop. یا سرویس را از تنظیمات اپ force-stop/‏destroy کن و ببین core/نوتیفیکیشن/پورت‌ها چه می‌شوند.
- ریسک: core یتیم (پورت اشغال، ترافیک از مسیر نامعلوم)، قطع ناگهانی، وضعیت UI دروغ.
- اصلاح پیشنهادی: مالکیت نسل‌دار (هر start یک sessionId؛ فقط مالک همان نسل حق stop دارد)، onDestroy یکسان و کامل در هر سه سرویس (stop core اگر مالک است، unregister، پاک‌کردن serviceControl اگر خودش است)، و جلوگیری از start سرویس دوم تا teardown اولی.

## C20 — فقط یادداشت: اتمیسیتی MMKV (دست‌نخورده)
همهٔ استورها `MULTI_PROCESS_MODE`‌اند (`MmkvManager.kt:51-59`) ولی عملیات منطقی چندکلیدی/چندفایلی‌اند و تراکنش ندارند: `encodeServerConfig` اول پروفایل را در `PROFILE_FULL_CONFIG` می‌نویسد، بعد فهرست را در `MAIN` و شاید `SELECTED_SERVER` را (`:238-255`)؛ `removeServer/removeServers/removeSubscription/purgeRemovedConfigTypes` چند استور را پشت سر هم دست‌کاری می‌کنند (`:291-382,586-600`). کرش/‏kill وسط کار یا رقابت UI و daemon (مثلاً subscription update هم‌زمان با حذف دستی) می‌تواند فهرستِ اشاره‌گر به پروفایلِ نیست، پروفایل یتیم، یا انتخابِ اشاره‌گر به guid حذف‌شده بسازد. خود MMKV هر encode تکی را اتمیک می‌کند؛ مشکل در سطح عملیات ترکیبی است. طبق دستور، فقط یادداشت است و هیچ تغییری پیشنهاد/اعمال نشده؛ اگر روزی دست بخورد، راه‌ها: نوشتن با ترتیب «داده بعد اشاره‌گر»، جاروی ترمیمی هنگام استارت، یا قفل بین‌پروسسی حول عملیات ترکیبی — و چون فرمت ذخیره‌سازی را لمس می‌کند، حتماً ask-first.

## R8/minify — فقط یادداشت: دست‌نخورده
در release ‏`isMinifyEnabled=false` است (`app/build.gradle.kts:57`) و `proguard-rules.pro` فقط کامنت قالب است؛ shrinkResources هم تنظیم نشده. طبق دستور دست نخورده ماند. یادداشت برای آینده: روشن‌کردنش بدون keep-rule برای Gson (مدل‌های DTO/‏ProfileItem با reflection)، MMKV، libv2ray/AWG JNI و کلاس‌های مانیفست ریسک شکست runtime دارد و حتماً باید با تست release واقعی همراه شود؛ سودش حجم و کمی مبهم‌سازی است، نه امنیت واقعی.

## Legacy ‏`ui/main` — فهرست، شمارش، اثبات بلااستفاده‌بودن

کلید ماجرا: `MainActivity.USE_XRAY_SCREEN = true` ثابت کامپایل است (`MainActivity.kt:70`) و تنها محل انتخاب صفحه `MainActivity.kt:268-287` است؛ شاخهٔ `else` یعنی `MainScreen` در بیلد فعلی **هرگز** اجرا نمی‌شود و راهی از تنظیمات/‏intent/‏deep-link برای برگرداندنش نیست (جست‌وجوی `USE_XRAY_SCREEN` فقط همان ۴ محل در MainActivity). پس هرچه فقط از `MainScreen` می‌رسد مرده است، ولی بخش بزرگی از `ui/main` هنوز زنده است چون `ui/xray` از آن import می‌کند. جست‌وجوها روی کل `app/src` (kt/java/xml/kts/pro) انجام شد: مانیفست فقط `MainActivity` را نام می‌برد؛ در res و proguard هیچ ارجاعی به بقیه نیست؛ reflection/‏`Class.forName` و NavHost/route رشته‌ای برای این‌ها نیست (ناوبری با intent صریح و رشته‌های مقصد در `MainActivity.navigateTo` است)؛ flavourها (fdroid/playstore/github) هیچ source set کدی ندارند (فقط res در dev/fdroid/pre_release) و هیچ‌کدام `USE_XRAY_SCREEN` را عوض نمی‌کنند؛ تنها تست مرتبط `MainImportMenuTest` (۴۳ خط) است که توابع زندهٔ `MainImportMenu` را تست می‌کند.

| فایل | خط | وضعیت | شواهد ارجاع |
|---|---:|---|---|
| `MainActivity.kt` | 471 | **زنده** (لانچر) | مانیفست `:56`؛ NotificationManager، UrlSchemeActivity، ScScannerActivity، AwgListActivity |
| `MainViewModel.kt` | 1343 | **زنده** | XrayScreen/XrayHeroCard/XrayServerList/XrayMiniConnectBar |
| `MainContract.kt` | 105 | **زنده** | `MainAction`/`SubscriptionInfoUi` در ۶ فایل xray |
| `MainRepository.kt` | 334 | **زنده** | فقط MainActivity، ولی در مسیر واقعی (receiver وضعیت سرویس) |
| `MainDataSource.kt` | 79 | **زنده** | MainRepository/MainViewModel |
| `MainServiceEvent.kt` | 24 | **زنده** | MainRepository/MainViewModel/MainDataSource |
| `MainDialogs.kt` | 55 | **زنده** | XrayScreen import می‌کند |
| `SubscriptionRoutingPrompt.kt` | 83 | **زنده** | از MainDialogs می‌رسد |
| `MainImportMenu.kt` | 446 | **زنده** | SheetMenuItem/DetailsSheet در XrayAwgPage؛ ImportMenuContent/ShareMethodDialog/ConfigInfo* در XrayScreen؛ تست دارد |
| `MainGroupSelector.kt` | 758 | نیمه‌زنده | فقط `GroupSelectorSheet` در XrayScreen؛ `GroupSelectorBar` و بقیه فقط MainScreen |
| `MainMoreSheet.kt` | 349 | نیمه‌زنده | ActionRow/ActionTile/RestartPill/RowDivider/MoreCardShape در XrayGroupMenuSheet؛ `MoreActionsSheet` فقط از MainTopBar (مرده) |
| `MainAutoCard.kt` | 302 | نیمه‌زنده | فقط `LocalAutoLive` (XrayScreen) و `BusyPhases` (XrayHeroCard)؛ بدنهٔ کارت فقط MainServerPager (مرده) |
| `MainConnectPill.kt` | 1319 | نیمه‌زنده | فقط `PillTextState`/`CrossfadeText` و دو ثابت PREF در xray؛ خود `MainConnectPill` فقط در MainScreen (اشاره‌های xray به آن کامنت‌اند) |
| `MainServerPager.kt` | 979 | تقریباً مرده | فقط `getProtocolDescription` در XrayServerList؛ بقیه فقط MainScreen/MainAutoCard |
| `MainScreen.kt` | 648 | **مرده** | تنها فراخوان شاخهٔ else با ثابت true؛ اشاره‌های بیرونی کامنت‌اند |
| `MainDrawer.kt` | 317 | **مرده** | فقط MainScreen |
| `MainGlass.kt` | 137 | **مرده** | فقط MainScreen/MainDrawer |
| `MainTopBar.kt` | 172 | **مرده** | فقط MainScreen (و ارجاع داخلی از MainGroupSelector) |
| `MainSmartGroup.kt` | 4 | **مرده** | `SMART_GROUP_REMARKS` هیچ ارجاعی در کل src ندارد |
| جمع main | 7925 | + تست 43 | |

جمع‌بندی legacy: حذف کل پوشه ممکن نیست؛ حدود ۱۲۷۸ خط کاملاً مرده (MainScreen+Drawer+Glass+TopBar+SmartGroup) و حدود ۳۷۰۷ خط نیمه‌مرده است که اول باید تکه‌های زنده‌اش (GroupSelectorSheet، اجزای MoreSheet، LocalAutoLive/BusyPhases، PillTextState/CrossfadeText/ثابت‌ها، getProtocolDescription) به `ui/xray` یا `ui/compose` منتقل شوند. تا وقتی `USE_XRAY_SCREEN` به‌عنوان راه برگشت نگه داشته شود، این کد «رزرو» است نه زباله؛ تصمیم حذف = ask-first (D4/B5) و در این تسک هیچ حذفی انجام نشد.

## وضعیت کلی
C1–C10 و C20 و R8 و حذف legacy همگی ask-first و اصلاح‌نشده‌اند؛ بازتولیدها استدلال از کدند و روی دستگاه تأیید نشده‌اند. اولویت پیشنهادی برای تصمیم‌گیری: C1 (یک‌خطی و پرریسک)، بعد C6/C4/C5 (هماهنگ‌کنندهٔ اتصال)، بعد C8/C9/C7، و C2/C3 به‌عنوان تصمیم محصولی.


---

# یافته‌های D1 تا D14 — پاک‌سازی و بومی‌سازی (v2Saraz)

- مبنا: `feature/auto-live-limit` @ `2a0e9c2`؛ اسنپ‌شات `~/workspace/v2saraz-audit/repo` (فایل‌های حذف‌شده هنوز در اسنپ‌شات هستند، چون اسنپ‌شات از مبناست؛ رشته‌های فارسیِ اصلاح‌شده در اسنپ‌شات اعمال شده‌اند).
- منبع وضعیت «ثابت‌شده»: `AUDIT.md` — حذف‌ها روی شاخهٔ `audit/ui-cleanup-2026-12-31` تا `2677cec`، رشته‌های فارسی در `41a197f`. هیچ‌کدام کامپایل/دستگاه تأیید نشده‌اند (بیلد در VM مسدود، لپ‌تاپ آفلاین، CI روی شاخهٔ audit اجرا نمی‌شود).
- **هشدار بازسازی:** شماره‌های D1، D2، D3، D4، D9، D10، D11، D12 و «رشته‌های فارسی» در AUDIT.md صریح‌اند. شماره‌گذاری D5 تا D8 و D13، D14 در AUDIT.md نیامده و این‌جا از روی شواهد اسنپ‌شات بازسازی شده؛ خودِ یافته‌ها با فایل:خط تأیید شده‌اند، ولی ممکن است شمارهٔ اصلی‌شان فرق داشته باشد.

| ID | شدت | فایل:خط | مشکل | بازتولید/اثبات | اصلاح | ریسک | وضعیت |
|---|---|---|---|---|---|---|---|
| D1 | کم | `MainConnectPill.kt` (ریشهٔ ریپو، ۲۷۸ خط) در برابر `V2rayNG/app/src/main/java/com/v2ray/ang/ui/main/MainConnectPill.kt` (۱۳۱۹ خط) | نسخهٔ قدیمی و جداافتادهٔ همان کامپوننت در ریشه؛ خارج از source set، کامپایل نمی‌شود ولی خواننده را گمراه می‌کند و ممکن است اشتباهی ویرایش شود | هر دو فایل `package com.v2ray.ang.ui.main` دارند؛ نسخهٔ ریشه ایمپورت‌های قدیمی‌تر دارد (diff ابتدای فایل)؛ هیچ ارجاعی در بیلد به نسخهٔ ریشه نیست | حذف نسخهٔ ریشه | خیلی کم؛ اگر نسخهٔ ریشه مرجع طراحی بوده، از تاریخچهٔ گیت قابل برگشت است | ✅ ثابت‌شده (حذف روی شاخهٔ audit) |
| D2 | کم | `liquid-glass-bottombar.patch` (۲۱۷ خط)، `v2rayng_animations.patch` (۲۳۱ خط) در ریشه | دو پچ یتیم؛ معلوم نیست اعمال شده‌اند یا نه و هیچ اسکریپت/CI آن‌ها را اعمال نمی‌کند | جست‌وجوی نام هر دو در `.github/`، `build.gradle.kts` و README: صفر ارجاع | حذف هر دو | کم؛ اگر پچ اعمال‌نشده‌ای بوده، محتوایش از دست می‌رود (از گیت قابل بازیابی) | ✅ ثابت‌شده (حذف) |
| D3 | کم | `V2rayNG/index.html` (۱۹۲۷ خط، ~۲۶۷KB)، `V2rayNG/script.js` (۲۲ خط)، `V2rayNG/styles.css` (۱۰۸ خط) | فایل‌های وبِ بی‌ربط داخل پروژهٔ اندروید؛ نه assets هستند نه در بیلد استفاده می‌شوند | در `app/src/main/assets` نیستند؛ هیچ ارجاعی در Gradle/CI به آن‌ها نیست | حذف هر سه | کم | ✅ ثابت‌شده (حذف) |
| D4 | متوسط | `ui/main/MainActivity.kt:70` (`USE_XRAY_SCREEN = true`)، `:268-286` (شاخهٔ `else` با `MainScreen`)؛ کل پکیج `ui/main/` نوزده فایل، ۷۹۲۵ خط | صفحهٔ قدیمی (legacy) پشت یک پرچم ثابتِ `true` مرده است ولی هنوز کامپایل و نگهداری می‌شود: `MainScreen` (۶۴۸)، `MainServerPager` (۹۷۹)، `MainGroupSelector` (۷۵۸)، `MainDrawer` (۳۱۷)، `MainTopBar` (۱۷۲) و بخش عمدهٔ `MainConnectPill`/`MainAutoCard` فقط از مسیر legacy می‌رسند. اما حذف کل پکیج ممکن نیست: `MainViewModel`، `MainContract`، `MainRepository`، `MainDataSource`، `MainImportMenu`، `MainMoreSheet` (ActionRow/ActionTile/RestartPill)، `MainGlass` و `CrossfadeText`/`BusyPhases` را صفحهٔ Xray مستقیم استفاده می‌کند | پرچم `const val` است، پس شاخهٔ legacy در عمل دست‌نیافتنی است؛ ایمپورت‌های `ui.xray` از `ui.main` فهرست اشتراکی‌ها را نشان می‌دهد | اول جدا کردن اشتراکی‌ها (انتقال به پکیج مشترک یا نگه‌داشتن در `ui/main`)، بعد حذف فایل‌های صرفاً legacy و خود پرچم؛ حدود ۴ تا ۴٫۵ هزار خط کم می‌شود | **زیاد**: بازگشت به صفحهٔ قدیمی از بین می‌رود؛ جداسازی اشتباه یعنی شکست کامپایل در صفحهٔ Xray؛ بدون بیلد تأییدشده انجام نشود | ❓ نیازمند تصمیم کاربر (ask-first) |
| D5 | متوسط | فهرست کامل پایین جدول | رشته‌های هاردکدِ قابل‌نمایش به کاربر (انگلیسی) در کد Kotlin، بیرون از `strings.xml`؛ در حالت فارسی هم انگلیسی می‌مانند و TalkBack هم همان را می‌خواند | grep روی `Text("…")` و `contentDescription = "…"` (فهرست پایین) | انتقال به `strings.xml` + ترجمهٔ فارسی و استفاده از `stringResource` | کم؛ فقط دقت در متن‌های دارای قالب/عدد | 🔴 باز |
| D6 | متوسط | `values/strings.xml` (۷۱۰ ورودی) در برابر `values-fa/strings.xml` (۷۰۸) | ۱۷ رشتهٔ فارسیِ جاافتاده (طبق AUDIT) + `confirm_delete_tunnel` | شمارش XML: بعد از اصلاح، فقط `app_name` (`translatable=false`، عمدی) و آرایهٔ `browser_dialer_mode` در فارسی نیستند؛ آن آرایه هم اصلاً استفاده نمی‌شود (کد فقط `browser_dialer_mode_value` را می‌خواند: `BaseServerActivity.kt:95`، `ServerActivity.kt:223`) | ترجمهٔ ۱۷ رشته + `confirm_delete_tunnel` (en/fa)؛ XML پارس و تأیید شد | کم | ✅ ثابت‌شده (`41a197f` + `9626ea4`)؛ باقی‌ماندهٔ جزئی پایین جدول |
| D7 | کم | `values-ar/bn/bqi-rIR/ru/vi/zh-rCN/zh-rTW/strings.xml` | هر زبان غیرفارسی حدود ۳۲۷ تا ۳۴۲ ورودی از ۷۱۰ را ندارد (~۴۷٪)؛ بقیه به انگلیسی برمی‌گردد و رابط مخلوط می‌شود. این زبان‌ها در انتخاب‌گر زبان تنظیمات عرضه می‌شوند (`arrays.xml:140-165`) | شمارش XML هر پوشه: ar ۳۶۸، bn ۳۶۹، bqi ۳۷۴، ru ۳۸۰، vi ۳۶۸، zh-rCN ۳۸۳، zh-rTW ۳۸۱ ورودی | تصمیم: یا نگه‌داشتن آگاهانه (fallback انگلیسی)، یا حذف زبان‌های ناقص از انتخاب‌گر، یا محدود کردن با `resConfigs` برای کم‌کردن حجم | کم؛ حذف زبان برای کاربر آن زبان شکست محسوب می‌شود | ❓ نیازمند تصمیم کاربر |
| D8 | کم | `values/strings.xml` و `res/drawable/` (۳۱۲ فایل) | ۶۵ رشته و ۵ drawable بدون هیچ ارجاع `R.string`/`R.drawable`/`@string`/`@drawable` در کد و XML (مثل `navigation_drawer_open/close`، خانوادهٔ `summary_pref_mux_*`، `toast_tg_app_not_found`؛ drawableها: `ic_action_done`، `ic_description_24dp`، `ic_lg_my_location_24dp`، `ic_outline_filter_alt_24`، `ic_select_all_24dp`) | اسکریپت تطبیق نام‌ها با کل سورس؛ ارجاع پویا هم نیست (`getIdentifier` در کد نیست، فقط یک کامنت در `FlagResources.kt:8`) | حذف رشته‌ها/drawableهای بی‌ارجاع (همراه با ترجمه‌هایشان در همهٔ زبان‌ها)؛ بهتر است با lint `UnusedResources` تأیید نهایی شود | کم تا متوسط؛ رشته‌ای که فقط از XML ترجیحات قدیمی ارجاع شود با حذف، بیلد را می‌شکند — کامپایل بعد از حذف لازم است | 🔴 باز |
| D9 | متوسط | `V2rayNG/app/build.gradle.kts:57` (`isMinifyEnabled = false`)؛ `app/proguard-rules.pro` (فقط قالب پیش‌فرض، بدون هیچ قاعدهٔ واقعی)؛ همان فایل `:149-150` (`checkReleaseBuilds=false`، `abortOnError=false`) | ریلیز بدون R8 منتشر می‌شود: بدون کوچک‌سازی کد، بدون obfuscation، بدون `shrinkResources`؛ APK بزرگ‌تر (به‌خصوص با `material-icons-extended`) و کد خواناتر. lint هم عملاً خاموش است | خواندن مستقیم build.gradle.kts و proguard-rules.pro؛ `shrinkResources` اصلاً تنظیم نشده | فعال‌کردن `isMinifyEnabled` + `isShrinkResources` و نوشتن قواعد keep برای MMKV/Gson/WorkManager/AAR هستهٔ Xray و AmneziaWG؛ تست ریلیز روی دستگاه | **زیاد**: R8 بدون قواعد درست، کرش زمان اجرا می‌دهد (reflection/سریال‌سازی/JNI)؛ بدون تست دستگاهی ریلیز خطرناک است | ❓ نیازمند تصمیم کاربر (ask-first، همراه حذف وابستگی‌ها) |
| D10 | کم | `app/src/dev/res/values/strings.xml`، `app/src/pre_release/res/values/strings.xml` | دو source set یتیم از آپ‌استریم؛ فلیور `dev`/`pre_release` در بیلد وجود ندارد (فقط `fdroid`/`playstore`/`github`) و محتوایشان هم برند قدیمی است (`v2rayNG (DEV)`، `v2rayNG (PR)`) | فهرست فلیورها در `build.gradle.kts:65-77`؛ هر پوشه فقط یک strings.xml دارد | حذف هر دو پوشه | خیلی کم | ✅ ثابت‌شده (حذف) |
| D11 | کم | `app/fdroid/release/output-metadata.json` + ده فایل `baselineProfiles/{0,1}/*.dm` | خروجی بیلدِ کامیت‌شده در ریپو؛ baselineها مال نسخهٔ ۲٫۳٫۲ هستند در حالی که نسخهٔ فعلی ۳٫۰٫۰ است (metadata فعلی ۳٫۰٫۰ را نشان می‌دهد، یعنی خروجی‌ها هم‌نسخه نیستند) | نام فایل‌های `.dm` در tree: `v2rayNG_2.3.2-fdroid_*.dm` ×۱۰، هرکدام ~۱۳KB | حذف پوشهٔ خروجی و اضافه‌کردن به `.gitignore` | کم؛ baseline profile واقعی اگر لازم باشد باید از بیلد تازه تولید شود، نه از فایل کهنه | ✅ ثابت‌شده (حذف) |
| D12 | کم | `libs/{arm64-v8a,armeabi-v7a,x86,x86_64}/hev-socks5-tunnel-bin` در ریشه (~۹۱۳KB مجموع) | چهار باینری hev کامیت‌شده که هیچ‌کس استفاده نمی‌کند: `jniLibs.srcDir("libs")` در `build.gradle.kts` به `app/libs` اشاره دارد نه ریشه، و `compile-hevtun.sh` کتابخانهٔ `.so` را از سورس می‌سازد | اندازه‌ها در tree (۲۴۱+۱۶۲+۲۶۴+۲۴۱KB)؛ جست‌وجوی `hev-socks5-tunnel-bin` در سورس و اسکریپت: صفر ارجاع | حذف هر چهار باینری | کم تا متوسط؛ اگر روزی tun2socks باینری لازم شود باید از اسکریپت کامپایل شود، نه فایل کهنه | ✅ ثابت‌شده (حذف) |
| D13 | کم | `app/build.gradle.kts:72-75` (فلیور `playstore`)، `fastlane/metadata/android/en-US/`، `.github/workflows/fastlane.yml` (فقط روی `master`)، `CR.md` | بقایای آپ‌استریم v2rayNG: توزیع فقط گیت‌هاب است ولی فلیور Play Store و متادیتای fastlane مانده؛ ورک‌فلوی fastlane روی شاخه‌ای تریگر می‌شود که استفاده نمی‌شود (`master`) پس هیچ‌وقت اجرا نمی‌شود؛ `CR.md` سیاست حریم خصوصی چینیِ v2rayNG به نام 2dust است، نه v2Saraz | خواندن فایل‌ها؛ CI اصلی فقط `assembleGithubRelease` می‌سازد (`build.yml:102`) | تصمیم: حذف فلیور playstore + fastlane + ورک‌فلو، و جایگزینی/حذف `CR.md` | کم؛ اگر روزی انتشار F-Droid/Play مطرح شود متادیتا لازم می‌شود (از گیت قابل برگشت) | ❓ نیازمند تصمیم کاربر |
| D14 | کم | `app/build.gradle.kts:180` (`implementation` برای `ui-tooling-preview`)، `:184` (`androidx.compose.material`)؛ `ui/glass/GlassStatePreviewActivity.kt` + `GlassStatePreviewScreen.kt`؛ `ui/xray/XrayHeroPreview.kt` | وابستگی و کد پیش‌نمایش در ریلیز: Material2 اصلاً import نمی‌شود (هر ۴۲ ایمپورت material فقط `material.icons` هستند که از `material-icons-extended` می‌آید)؛ `ui-tooling-preview` باید `debugImplementation` باشد؛ صفحهٔ پیش‌نمایش Glass در مانیفست نیست (کد مردهٔ شیپ‌شده) و `@Preview`های XrayHero هم در APK ریلیز می‌مانند | grep ایمپورت‌ها: صفر ایمپورت غیرآیکنی از `androidx.compose.material.`؛ نبود `GlassStatePreviewActivity` در AndroidManifest | حذف `material`، انتقال tooling-preview به debug، حذف/انتقال previewها به source set دیباگ؛ با D9 (R8) اثر حجمش بیشتر می‌شود | کم تا متوسط؛ حذف material اگر وابستگی گذرا (transitive) چیزی را تأمین کند با کامپایل معلوم می‌شود | 🔴 باز (بخشی از «حذف وابستگی‌ها»ی ask-first در AUDIT) |

## بررسی باقی‌مانده: رشته‌های هاردکد و فارسیِ جاافتاده

### هاردکدهای قابل‌نمایش (D5) — هنوز باز

متن‌های نمایشی:

- `ui/xray/XrayChrome.kt:737` — `"Clear search"` (contentDescription)
- `ui/xray/XrayChrome.kt:785` — `"Update subscription"` (contentDescription)
- `ui/xray/XrayChrome.kt:856` — `"Select subscription"` (contentDescription)
- `ui/xray/XrayServerRow.kt:571` — `"Pinned"` (contentDescription)
- `ui/ScannerActivity.kt:206` — `"Torch"`، `:218` — `"select image"` (contentDescription)
- `ui/server/ServerProxyChainActivity.kt:369` — `"Remove"` (contentDescription)
- `ui/awg/AwgListActivity.kt:179` — `"WireGuard / AmneziaWG"` (عنوان؛ اسم خاص است، شاید عمدی)
- `ui/xray/XrayScreen.kt:914` — `"v2Saraz"` (برند؛ عمدی)

فقط در مسیر legacy (با حذف D4 خودبه‌خود می‌روند): `MainTopBar.kt:95,102,114,123,131` (`Back`/`Menu`/`filter`/`Add`/`More`)، `MainServerPager.kt:528,535,545` (`Test`/`Share`/`Delete`)، `MainConnectPill.kt:590` (کامنت `"Testing…"`) .

فقط پیش‌نمایش/توسعه (با D14 می‌روند): `GlassStatePreviewScreen.kt:96,98,102,181`، `XrayHeroPreview.kt:226` (`"Servers"`) .

هاردکد فارسیِ نمایشی وجود ندارد؛ موارد فارسیِ پیدا شده فقط در کامنت‌اند (`MainConnectPill.kt:747`، `AutoLiveLimitSheet.kt:70,77`) و نرمال‌سازی جست‌وجو (`SettingsSearch.kt:23`). برچسب‌های انیمیشن (`label = "heroFill"` و مانند آن) متن کاربر نیستند و شمرده نشده‌اند.

### فارسیِ جاافتاده بعد از اصلاح D6

- کلید گمشدهٔ واقعی: فقط آرایهٔ `browser_dialer_mode` که استفاده نمی‌شود (بالا)؛ `app_name` عمداً `translatable=false` است. `strings_sub_routing.xml` و `strings_sub_routing_geo.xml` در فارسی کامل‌اند (۵/۵ و ۴/۴). `arrays.xml` نسخهٔ فارسی ندارد ولی تقریباً همهٔ آرایه‌ها `translatable=false` هستند؛ استثنای قابل‌نمایش `vpn_interface_address` (`arrays.xml:208`، استفاده در `SettingsActivity.kt:266`) به انگلیسی برمی‌گردد.
- ۲۳ ورودی در فارسی عیناً انگلیسی مانده‌اند. بیشترشان اصطلاح فنیِ قابل‌قبول‌اند (`gRPC Authority`، `Alpn`، `SpiderX`، `SOCKS5 UDP`، `QR code`، `TCPING`، `User Agent` و مانند آن)، ولی این‌ها ترجمهٔ واقعی می‌خواهند: `server_lab_final_mask`، `server_lab_pinned_ca256`، `pinned_ca256_action_fetch`، `toast_fetch_cert_sha256_success`، `toast_fetch_cert_sha256_failed`، `summary_pref_double_column_display`، `title_pref_group_all_display`، `summary_pref_group_all_display`، `title_outbound_domain_resolve_method` و آرایهٔ `outbound_domain_resolve_method` (استفاده در `SettingsActivity.kt:272`)، `summary_scan_qrcode`.

## جمع‌بندی وضعیت

- ثابت‌شده روی شاخهٔ audit (کامپایل/دستگاه تأیید نشده): D1، D2، D3، D6، D10، D11، D12.
- نیازمند تصمیم کاربر: D4 (حذف legacy)، D7 (زبان‌های ناقص)، D9 (R8 + حذف وابستگی)، D13 (بقایای آپ‌استریم).
- باز و کم‌ریسک: D5 (هاردکدها)، D8 (منابع بی‌استفاده)، D14 (وابستگی/preview).
- هیچ تغییر کدی در این بررسی انجام نشد؛ فقط همین فایل نوشته شد.


## Unrecovered findings

| ID | severity | file:line | problem | reproduce | proposed fix | risk | status |
|---|---|---|---|---|---|---|---|
| C11-C19, C21-C49 (except C15 fixed earlier, C20 note) | unknown | - | Original detail not saved in AUDIT.md; not reconstructed in this round | - | Re-audit non-UI slice | unknown | open |
