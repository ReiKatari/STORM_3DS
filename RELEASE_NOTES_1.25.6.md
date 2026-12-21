# STORM 3DS 1.25.6

## Русский (RU)
- **Единая терминология и локализация (E309):** очищены сокращения и лишние слова (`Вкл`/`сейчас`/`(ТИТ)`/`(CRT)`) в ресурсах Android (12 языков) и переводе Qt6, синхронизированы канонические названия разделов и заголовков.
- **Единые модальные окна и темы диалогов (E310):** все системные и Compose-диалоги переведены на единую обёртку `StormModalDialog` и тёмный стиль `WatermelonAlertDialog` с закрытием кнопкой Назад/ESC и уникальными иконками меню.
- **Устранение горизонтальных прокруток и тесных строк (E311):** ленты фильтров, вкладок и чипов заменены на адаптивный перенос `FlowRow`, убраны `HorizontalScrollView` в редакторе раскладки и горизонтальная прокрутка в окне настроек Qt6, добавлены `maxLines`, `TextOverflow.Ellipsis` и корректное распределение ширины.
- **Безопасная геометрия оверлеев и окон Qt6 (E312):** размеры всех окон Qt6 приведены к `<= 1140x680` (`main.ui` `1120x660`, `configure_enhancements.ui` `639x660`, `configure_input.ui` `716x660`), переименованы геометрические переменные и добавлен детерминированный тест `bezelInvariantRail` для 3DS/New 3DS.
- **Флаги Release, SIMD-перемотка и кэширование DSP (E313, E314, E315):** добавлены Release-флаги MSVC (`/O2 /Oi /Ot /Gy /OPT:REF /OPT:ICF /MP2`) и выравнивание страниц `16384` байт для Android, закэшированы коэффициенты `std::exp()` в обеих копиях `StormAudioStereoPanorama.hpp` с сохранением двухступенчатого DSP, добавлена SIMD-проверка дельт (`veorq_u8`/SSE2) в буфер перемотки и стабильные `key=` для списков `LazyColumn`.

## English (EN)
- **Canonical 12-Locale Terminology (E309):** removed abbreviations and clutter (`Вкл`/`сейчас`/`(ТИТ)`/`(CRT)`) across Android resources and Qt6 Russian localization, aligned canonical labels.
- **Unified Modal Dialogs & Themes (E310):** routed raw Compose `AlertDialog` calls through `StormModalDialog` and styled all XML/AppCompat/Material dialog builders with `WatermelonAlertDialog` and Back/ESC dismissal.
- **Zero Non-Exempt Horizontal Scrolls & Crammed Rows (E311):** replaced option/filter/tab strips with adaptive `FlowRow`, removed `HorizontalScrollView` in the layout editor and Qt6 settings horizontal scrollbar, and added `weight`, `maxLines`, and `TextOverflow.Ellipsis` constraints.
- **Safe Overlay & Qt6 Window Geometry (E312):** resized Qt6 windows to fit `<= 1140x680` (`main.ui` `1120x660`, `configure_enhancements.ui` `639x660`, `configure_input.ui` `716x660`), cleaned bezel width naming, and added deterministic `bezelInvariantRail` overlap tests.
- **Release Flags, SIMD Rewind & Cached DSP (E313, E314, E315):** added MSVC Release optimization/GC flags (`/O2 /Oi /Ot /Gy /OPT:REF /OPT:ICF /MP2`) and Android 16KB page-size linker flag, cached `std::exp()` coefficients by `sample_rate` in both `StormAudioStereoPanorama.hpp` copies (preserving Dual-Stage DSP), wired SIMD `diff_segment_64` (`veorq_u8`/SSE2) in `storm3ds_rewind.cpp`, and added stable `LazyColumn` keys.

## Español (ES)
- **STORM 3DS 1.25.6:** Terminologia canonica en 12 idiomas, dialogos unificados `StormModalDialog` y tema oscuro `WatermelonAlertDialog`, barras de filtros/pestanas adaptativas con `FlowRow` sin desplazamiento horizontal, ventanas Qt6 `<= 1140x680`, prueba `bezelInvariantRail`, banderas Release MSVC/16KB, coeficientes `std::exp()` cacheados en DSP estereo, delta SIMD en rebobinado y claves estables en `LazyColumn`.

## Français (FR)
- **STORM 3DS 1.25.6:** Terminologie canonique en 12 langues, dialogues unifies `StormModalDialog` et style sombre `WatermelonAlertDialog`, barres de filtres/onglets adaptatives `FlowRow` sans defilement horizontal, fenetres Qt6 `<= 1140x680`, test `bezelInvariantRail`, drapeaux Release MSVC/16KB, coefficients `std::exp()` mis en cache dans le DSP stereo, delta SIMD du rembobinage et cles stables `LazyColumn`.

## Deutsch (DE)
- **STORM 3DS 1.25.6:** Einheitliche 12-Sprachen-Terminologie, `StormModalDialog` und dunkles `WatermelonAlertDialog`-Theme, adaptive `FlowRow`-Filterleisten ohne horizontales Scrollen, Qt6-Fenster `<= 1140x680`, `bezelInvariantRail`-Geometrietest, MSVC/16KB-Release-Flags, zwischengespeicherte `std::exp()`-Koeffizienten im Stereo-DSP, SIMD-Rewind-Delta und stabile `LazyColumn`-Keys.

## Italiano (IT)
- **STORM 3DS 1.25.6:** Terminologia canonica in 12 lingue, finestre `StormModalDialog` e tema scuro `WatermelonAlertDialog`, filtri/schede adattivi `FlowRow` senza scorrimento orizzontale, finestre Qt6 `<= 1140x680`, test `bezelInvariantRail`, flag Release MSVC/16KB, coefficienti `std::exp()` memorizzati nel DSP stereo, delta SIMD di riavvolgimento e chiavi stabili `LazyColumn`.

## Português (PT-BR)
- **STORM 3DS 1.25.6:** Terminologia canonica em 12 idiomas, dialogos unificados `StormModalDialog` e tema escuro `WatermelonAlertDialog`, filtros/abas adaptativos com `FlowRow` sem rolagem horizontal, janelas Qt6 `<= 1140x680`, teste `bezelInvariantRail`, flags Release MSVC/16KB, coeficientes `std::exp()` em cache no DSP estereo, delta SIMD no retrocesso e chaves estaveis em `LazyColumn`.

## Bahasa Indonesia (ID)
- **STORM 3DS 1.25.6:** Terminologi kanonis 12 bahasa, dialog terpadu `StormModalDialog` dan tema gelap `WatermelonAlertDialog`, filter/tab adaptif `FlowRow` tanpa gulir horizontal, jendela Qt6 `<= 1140x680`, uji `bezelInvariantRail`, flag Release MSVC/16KB, cache koefisien `std::exp()` pada DSP stereo, delta SIMD rewind, dan kunci stabil `LazyColumn`.

## 日本語 (JA)
- **STORM 3DS 1.25.6:** 12言語の用語統一、`StormModalDialog` とダークテーマ `WatermelonAlertDialog` への統合、横スクロールを排した `FlowRow` 折り返しUI、Qt6ウィンドウ `<= 1140x680` 調整、`bezelInvariantRail` 幾何テスト、MSVC/16KB Releaseフラグ、ステレオDSPの `std::exp()` 係数キャッシュ、SIMD巻き戻し差分、`LazyColumn` の安定 `key=` を実装しました。

## 한국어 (KO)
- **STORM 3DS 1.25.6:** 12개 언어 용어 통일, `StormModalDialog` 및 다크 `WatermelonAlertDialog` 통합, 가로 스크롤을 제거한 `FlowRow` 적응형 UI, Qt6 창 `<= 1140x680` 조정, `bezelInvariantRail` 기하 테스트, MSVC/16KB Release 플래그, 스테레오 DSP `std::exp()` 계수 캐시, SIMD 되감기 델타, `LazyColumn` 안정 `key=`를 적용했습니다。

## 简体中文 (ZH-Hans)
- **STORM 3DS 1.25.6:** 统一 12 语言术语，整合 `StormModalDialog` 与深色 `WatermelonAlertDialog`，使用自适应 `FlowRow` 移除横向滚动条，调整 Qt6 窗口至 `<= 1140x680`，新增 `bezelInvariantRail` 几何测试，补充 MSVC/16KB Release 优化标志，缓存双阶立体声 DSP `std::exp()` 系数，接入 SIMD 回溯差分并补齐 `LazyColumn` 稳定 `key=`。

## हिन्दी (HI)
- **STORM 3DS 1.25.6:** 12 भाषाओं की एकीकृत शब्दावली, `StormModalDialog` व डार्क `WatermelonAlertDialog`, बिना क्षैतिज स्क्रॉल वाला `FlowRow` UI, Qt6 विंडो `<= 1140x680`, `bezelInvariantRail` ज्योमेट्री टेस्ट, MSVC/16KB Release फ्लैग, स्टीरियो DSP में कैश्ड `std::exp()` गुणांक, SIMD रिवाइंड डेल्टा और `LazyColumn` स्थिर `key=` जोड़ा गया।
