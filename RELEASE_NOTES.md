# STORM 3DS 1.24.0

## Русский (RU)
- **Единые оверлеи, 3D-анимации и 8-осевой аркадный рычаг:** обновлена анимация утапливания крестовины во всех эмуляторах, добавлен анимированный 8-осевой рычаг для аркадных платформ, горячие клавиши скрываются по умолчанию в аккуратную 2-рядную панель с быстрой заменой и переменой местами стика и крестовины.
- **Стабильный Vulkan 1.0 и поворот экрана:** устранен ложный откат Vulkan на OpenGL при повороте в ландшафтный режим и добавлены безопасные фоллбэки Vulkan 1.0 для старых устройств.
- **Ядро, производительность и исправления:** унифицирована анимация утапливания крестовины по стандарту STORM и улучшена совместимость Vulkan 1.0.

## English (EN)
- **Unified Overlays, 3D Press Animations & 8-Way Arcade Lever:** upgraded inward-depress D-Pad animations across all emulators, added an animated 8-way arcade lever for arcade systems, and unified hotkeys into a hidden-by-default 2-row drawer with 1-tap D-Pad/Stick toggle and position swap.
- **Stable Vulkan 1.0 & Landscape Rotation:** eliminated false Vulkan-to-OpenGL fallbacks during landscape rotation and added safe Vulkan 1.0 fallbacks for older devices.
- **Core, Performance & Fixes:** unified inward-depress D-Pad animation to the STORM standard and improved Vulkan 1.0 compatibility.

## Español (ES)
- **STORM 3DS 1.24.0:** Animaciones unificadas de cruceta hundida, palanca arcade de 8 direcciones, panel desplegable de 2 filas para teclas rapidas con intercambio de cruceta y stick, correccion de Vulkan 1.0 en horizontal y mejoras de rendimiento y estabilidad.

## Français (FR)
- **STORM 3DS 1.24.0:** Animations unifiees de croix directionnelle, levier arcade 8 directions, tiroir de raccourcis sur 2 lignes masque par defaut avec permutation croix/stick, correctif Vulkan 1.0 en mode paysage et optimisations de performances.

## Deutsch (DE)
- **STORM 3DS 1.24.0:** Einheitliche 3D-Steuerkreuz-Animationen, animierter 8-Wege-Arcade-Hebel, standardmaessig ausgeblendete 2-zeilige Hotkey-Leiste mit D-Pad/Stick-Tausch, Vulkan-1.0-Querformat-Fix sowie Leistungs- und Stabilitaetsverbesserungen.

## Italiano (IT)
- **STORM 3DS 1.24.0:** Animazioni unificate del D-Pad, leva arcade a 8 direzioni, pannello tasti rapidi su 2 righe nascosto di default con scambio D-Pad/Stick, correzione Vulkan 1.0 in orizzontale e miglioramenti di prestazioni e stabilita.

## Português (PT-BR)
- **STORM 3DS 1.24.0:** Animacoes unificadas do D-Pad, alavanca arcade de 8 direcoes, painel recolhivel de atalhos em 2 linhas com troca de posicao D-Pad/Stick, correcao do Vulkan 1.0 no modo paisagem e melhorias de desempenho e estabilidade.

## Bahasa Indonesia (ID)
- **STORM 3DS 1.24.0:** Animasi D-Pad terpadu, tuas arkade 8 arah, panel tombol pintas 2 baris tersembunyi secara default dengan penukaran posisi D-Pad/Stick, perbaikan Vulkan 1.0 mode lanskap, serta peningkatan performa dan stabilitas.

## 日本語 (JA)
- **STORM 3DS 1.24.0:** 全エミュレータ共通の十字キー押し込みアニメーション、8方向アーケードレバー、標準非表示の2段ホットキーパネル(十字キー/スティック切替・位置入替対応)、横画面Vulkan 1.0修正、パフォーマンスと安定性の向上を実施しました。

## 한국어 (KO)
- **STORM 3DS 1.24.0:** 통합 십자키 눌림 애니메이션, 8방향 아케이드 레버, 기본 숨김 2줄 단축키 패널(십자키/스틱 전환 및 위치 교환 지원), 가로 화면 Vulkan 1.0 수정 및 성능/안정성 개선을 적용했습니다.

## 简体中文 (ZH-Hans)
- **STORM 3DS 1.24.0:** 统一十字键下沉按压动画与8方向街机摇杆，新增默认隐藏的双行快捷键抽屉(支持十字键与摇杆切换及位置互换)，修复横屏 Vulkan 1.0 回退问题并全面优化核心性能与稳定性。

## हिन्दी (HI)
- **STORM 3DS 1.24.0:** एकीकृत D-Pad एनिमेशन, 8-दिशा आर्केड लीवर, डिफॉल्ट रूप से छिपा हुआ 2-पंक्ति हॉटकी पैनल (D-Pad/स्टिक स्विच और स्थान अदला-बदली सहित), लैंडस्केप Vulkan 1.0 सुधार तथा प्रदर्शन और स्थिरता अनुकूलन शामिल हैं।

---

# STORM 3DS 1.23.0

## Русский (RU)
- **Vulkan 1.0 и поддержка драйвера MaliSX2 0.7.0:** снижено минимальное требование Vulkan с 1.1 до 1.0 для старых устройств и внедрена полная поддержка драйвера `bmdhacks/malisx2` 0.7.0 (включая GPU Mali 5-го поколения и Android 9+).
- **Гибкая настройка управления и оверлеев:** расширены настройки оверлея (иконки, цветовые акценты, стили стиков и кнопок) и исправлено срабатывание анимации левого стика при нажатии на крестовину.
- **Оптимизация и исправления платформы:** исправлено переключение режимов производительности в настройках видео, снижено минимальное требование Vulkan до 1.0 и обновлен драйвер `bmdhacks/malisx2` 0.7.0.

## English (EN)
- **Vulkan 1.0 & MaliSX2 0.7.0 Driver Support:** lowered minimum Vulkan requirement from 1.1 to 1.0 for older devices and integrated full `bmdhacks/malisx2` 0.7.0 driver support (including 5th-gen Mali GPUs and Android 9+).
- **Flexible Controls & Overlay Customization:** expanded touch overlay customization (icons, accent colors, stick and button styles) and fixed D-Pad presses triggering left stick animation.
- **Platform Optimizations & Fixes:** fixed performance mode switching in video settings, lowered minimum Vulkan requirement to 1.0, and updated `bmdhacks/malisx2` 0.7.0 driver support.

## Español (ES)
- **STORM 3DS 1.23.0:** Soporte completo de Vulkan 1.0 y controlador `bmdhacks/malisx2` 0.7.0, personalizacion flexible de controles y superposiciones, ademas de mejoras de rendimiento y estabilidad de plataforma.

## Français (FR)
- **STORM 3DS 1.23.0:** Prise en charge de Vulkan 1.0 et du pilote `bmdhacks/malisx2` 0.7.0, personnalisation avancee des commandes tactiles, ainsi que des optimisations de performances et correctifs de plateforme.

## Deutsch (DE)
- **STORM 3DS 1.23.0:** Volle Vulkan-1.0-Unterstuetzung und `bmdhacks/malisx2` 0.7.0 Treiberintegration, flexible Overlay- und Steuerungsanpassung sowie Plattform-Optimierungen und Fehlerbehebungen.

## Italiano (IT)
- **STORM 3DS 1.23.0:** Supporto completo Vulkan 1.0 e driver `bmdhacks/malisx2` 0.7.0, personalizzazione avanzata dei controlli e degli overlay, insieme a miglioramenti di prestazioni e stabilita.

## Português (PT-BR)
- **STORM 3DS 1.23.0:** Suporte a Vulkan 1.0 e driver `bmdhacks/malisx2` 0.7.0, personalizacao flexivel de controles e overlays, alem de otimizacoes de desempenho e correcoes de plataforma.

## Bahasa Indonesia (ID)
- **STORM 3DS 1.23.0:** Dukungan penuh Vulkan 1.0 dan driver `bmdhacks/malisx2` 0.7.0, kustomisasi kontrol dan overlay yang fleksibel, serta optimasi performa dan perbaikan platform.

## 日本語 (JA)
- **STORM 3DS 1.23.0:** Vulkan 1.0対応および `bmdhacks/malisx2` 0.7.0 ドライバー統合、柔軟なオーバーレイ・操作カスタマイズ、プラットフォーム最適化と不具合修正を実施しました。

## 한국어 (KO)
- **STORM 3DS 1.23.0:** Vulkan 1.0 지원 및 `bmdhacks/malisx2` 0.7.0 드라이버 통합, 유연한 오버레이 및 컨트롤 사용자 지정, 플랫폼 성능 최적화와 오류 수정을 적용했습니다.

## 简体中文 (ZH-Hans)
- **STORM 3DS 1.23.0:** 完整支持 Vulkan 1.0 与 `bmdhacks/malisx2` 0.7.0 驱动，新增灵活的触控覆盖层与按键定制，并进行平台性能优化与问题修复。

## हिन्दी (HI)
- **STORM 3DS 1.23.0:** Vulkan 1.0 और `bmdhacks/malisx2` 0.7.0 ड्राइवर समर्थन, लचीला कंट्रोल व ओवरले कस्टमाइजेशन, तथा प्लेटफॉर्म प्रदर्शन अनुकूलन और बग सुधार शामिल किए गए हैं।

---

# STORM 3DS 1.22.1

## Русский (RU)
- **STORM GAMES WORLD - фильтр «Все» по умолчанию:** на Android и Windows (Qt) вкладка и фильтр «Все» / «All» гарантированно располагаются первыми и выбираются по умолчанию при открытии каталога.
- **Исправления загрузки обложек (BoxArt / SGW):** добавлен резервный поиск обложек по `coverUrl` из каталога и индекса SGW на локальных карточках игр, расширено сопоставление репозиториев Libretro для `Nintendo 3DS`, `New Nintendo 3DS`, `Nintendo DS`, `DSi`, `DSiWare` и `Nintendo Virtual Boy`, а также добавлена очистка символов (`&` -> `_` и `*/:?<>|`) перед URL-кодированием.
- **Встроенный BIOS и системные шрифты:** добавлен `shared_font.bin` в дистрибутив Windows (`dist/windows/bios/3ds/shared_font.bin`), настроена упаковка `bios/` в `Build_Installer.ps1`, автоматическое копирование в `sysdata/` и резервное чтение на Windows и Android.
- **Единый компактный бейдж `RA`:** унифицирован компактный бейдж `RA` для игр с RetroAchievements на карточках и в окне подробностей на Android и Windows (Qt).

## English (EN)
- **STORM GAMES WORLD Default "All" Filter:** ensured the "All" / "Все" tab and filter are strictly first and selected by default when opening the store on Android and Windows (Qt).
- **BoxArt & SGW Cover Loading Fixes:** added SGW `coverUrl` fallback on local game cards, expanded Libretro repository mapping for `Nintendo 3DS`, `New Nintendo 3DS`, `Nintendo DS`, `DSi`, `DSiWare`, and `Nintendo Virtual Boy`, and sanitized `&` -> `_` plus `*/:?<>|` before URL encoding.
- **Embedded BIOS & Shared Font Wiring:** added `shared_font.bin` to `dist/windows/bios/3ds/`, bundled `dist/windows/bios/` in `Build_Installer.ps1`, and wired automatic sysdata seeding and runtime fallback lookup across Windows C++ and Android.
- **Unified Compact `RA` Badge:** standardized the RetroAchievements badge text to compact `RA` across Android game cards/SGW UI and Windows (Qt).

## Español (ES)
- **STORM 3DS 1.22.1:** Filtro "Todos" primero y por defecto en SGW, respaldo de portadas `coverUrl` en tarjetas locales y mapeo Libretro ampliado (3DS, New 3DS, DS/DSi/DSiWare, Virtual Boy) con saneamiento de nombres, `shared_font.bin` y BIOS integrados en Windows/Android, e insignia compacta `RA`.

## Français (FR)
- **STORM 3DS 1.22.1:** Filtre "Tout" en premier et par defaut dans SGW, secours `coverUrl` sur les cartes locales et mappage Libretro etendu (3DS, New 3DS, DS/DSi/DSiWare, Virtual Boy) avec assainissement des noms, `shared_font.bin` et BIOS integres sous Windows/Android, et badge compact `RA`.

## Deutsch (DE)
- **STORM 3DS 1.22.1:** SGW-Filter "Alle" zuerst und standardmaessig aktiv, `coverUrl`-Fallback fuer lokale Karten sowie erweitertes Libretro-Mapping (3DS, New 3DS, DS/DSi/DSiWare, Virtual Boy) mit Namensbereinigung, integrierte `shared_font.bin`- und BIOS-Einbindung fuer Windows/Android sowie kompaktes `RA`-Abzeichen.

## Italiano (IT)
- **STORM 3DS 1.22.1:** Filtro "Tutti" primo e predefinito in SGW, fallback `coverUrl` sulle schede locali e mappatura Libretro estesa (3DS, New 3DS, DS/DSi/DSiWare, Virtual Boy) con sanitizzazione dei nomi, `shared_font.bin` e BIOS integrati su Windows/Android e badge compatto `RA`.

## Português (PT-BR)
- **STORM 3DS 1.22.1:** Filtro "Todos" em primeiro e por padrao na SGW, fallback de `coverUrl` nos cartoes locais e mapeamento Libretro ampliado (3DS, New 3DS, DS/DSi/DSiWare, Virtual Boy) com sanitizacao de nomes, `shared_font.bin` e BIOS integrados no Windows/Android e selo compacto `RA`.

## Bahasa Indonesia (ID)
- **STORM 3DS 1.22.1:** Filter "Semua" di posisi pertama dan default di SGW, fallback `coverUrl` pada kartu lokal serta pemetaan Libretro yang diperluas (3DS, New 3DS, DS/DSi/DSiWare, Virtual Boy) dengan sanitasi nama file, integrasi `shared_font.bin` dan BIOS di Windows/Android, serta lencana ringkas `RA`.

## 日本語 (JA)
- **STORM 3DS 1.22.1:** SGWの「すべて」フィルタを先頭・デフォルト化し、ローカルカードへのSGW `coverUrl` フォールバック対応とLibretroリポジトリ対応拡充（3DS、New 3DS、DS/DSi/DSiWare、Virtual Boy）およびURLエンコード前の記号サニタイズ、Windows/Androidでの `shared_font.bin` ・BIOS同梱とランタイム参照、コンパクトな `RA` バッジ統一を実施しました。

## 한국어 (KO)
- **STORM 3DS 1.22.1:** SGW "전체" 필터의 첫 위치 및 기본 선택 보장, 로컬 카드 SGW `coverUrl` 폴백과 Libretro 저장소 매핑 확장(3DS, New 3DS, DS/DSi/DSiWare, Virtual Boy) 및 파일명 특수문자 정리, Windows/Android용 `shared_font.bin` 및 BIOS 내장/런타임 연결, 통합 컴팩트 `RA` 배지를 적용했습니다.

## 简体中文 (ZH-Hans)
- **STORM 3DS 1.22.1:** 确保 SGW“全部”筛选位于首位并默认选中，新增本地卡片的 SGW `coverUrl` 封面回退、扩展 Libretro 仓库映射（3DS、New 3DS、DS/DSi/DSiWare、Virtual Boy）及 URL 编码前符号清理，完善 Windows 与 Android 的 `shared_font.bin` 与内置 BIOS 打包和运行时查找，并统一紧凑 `RA` 徽章。

## हिन्दी (HI)
- **STORM 3DS 1.22.1:** SGW में "सभी" फिल्टर को पहले व डिफ़ॉल्ट रूप से सेट किया गया, लोकल कार्ड पर SGW `coverUrl` फ़ॉलबैक व विस्तारित Libretro मैपिंग (3DS, New 3DS, DS/DSi/DSiWare, Virtual Boy) के साथ नाम सैनिटाइज़ेशन जोड़ा गया, Windows/Android में `shared_font.bin` और BIOS बंडलिंग व रनटाइम पथ जोड़े गए, तथा कॉम्पैक्ट `RA` बैज एकीकृत किया गया।

---

# STORM 3DS 1.22.0

## Русский (RU)
- **Кристально четкое изображение без размытия и сдвига цвета:** по умолчанию включен режим пиксельной резкости, сохранение оригинальной цветопередачи во всех шейдерах/бэкендах и 100% заполнение экрана по высоте в горизонтальной ориентации с сохранением исходных пропорций.
- **Студийные рамки и защита от конфликтов:** добавлены высокодетализированные безелы (альбомный и портретный режимы в стиле Mega Bezel / Duimon) и автоматическая взаимная блокировка конфликтующих опций (3D-скины и рамки, шейдеры и встроенные фильтры, FSR 3.1, соотношение сторон).
- **AMD FSR 3.1 (6 профилей):** добавлен полный 6-уровневый масштабатор AMD FSR 3.1 с режимом «Супер качество (80%)» по умолчанию.
- **STORM GAMES WORLD и платформы:** устранено дублирование карточек обновлений, добавлено мгновенное обновление статуса при установке, обновлении и удалении игр, возвращены полные названия платформ, связанные вкладки фильтров, встроенные BIOS-файлы и оптимизации производительности.
- **Мультиплеер (4 режима):** полная поддержка локальной игры, локальной сети (LAN), игры через интернет по коду комнаты и режима «Локальный через интернет».

## English (EN)
- **Crisp Zero-Blur Video & Color Fidelity:** pixel-sharp default filtering, color-neutral swapchains/shaders, and full top-to-bottom height scaling in landscape while preserving original aspect ratio.
- **Studio Bezels & Setting Interlocks:** high-resolution landscape and portrait Mega Bezel / Duimon studio bezels plus automatic mutual exclusion for conflicting video/netplay options (including 3D Skin vs Bezel).
- **AMD FSR 3.1 (6 Tiers):** full 6-tier AMD FidelityFX FSR 3.1 pipeline defaulting to Super Quality (80%).
- **STORM GAMES WORLD, Platforms & Core Speed:** canonical update card deduplication, live install/update/delete status sync, full official platform names with linked tabs, and embedded BIOS assets.
- **4-Mode Multiplayer:** Local, LAN Discovery/TCP, Internet Room Code Relay, and Local-over-Internet tunneling.

## Español (ES)
- **STORM 3DS 1.22.0:** Video nitido sin desenfoque ni alteracion de color, altura completa en horizontal con proporcion original, biseles HD en vertical y horizontal, AMD FSR 3.1 (Super Quality 80%), bloqueo automatico de ajustes conflictivos, BIOS integrados y multijugador Local, LAN, Internet y Local por Internet.

## Français (FR)
- **STORM 3DS 1.22.0:** Image nette sans flou ni derive de couleur, hauteur 100% en paysage avec ratio original, bordures HD portrait/paysage, AMD FSR 3.1 (Super Quality 80%), verrouillage mutuel des options conflictuelles, BIOS integres et multijoueur Local, LAN, Internet et Local sur Internet.

## Deutsch (DE)
- **STORM 3DS 1.22.0:** Gestochen scharfes Bild ohne Unschaerfe oder Farbverschiebung, volle Hoehe im Querformat bei Original-Seitenverhaeltnis, HD-Bezels im Hoch- und Querformat, AMD FSR 3.1 (Super Quality 80%), automatische Konfliktsperre, integrierte BIOS-Dateien und Mehrspieler (Lokal, LAN, Internet, Lokal ueber Internet).

## Italiano (IT)
- **STORM 3DS 1.22.0:** Video nitido pixel-perfetto senza alterazioni di colore, schermo a tutta altezza in orizzontale con proporzioni originali, cornici HD verticali e orizzontali, AMD FSR 3.1 (Super Quality 80%), blocco automatico delle impostazioni in conflitto, BIOS integrati e multigiocatore Locale, LAN, Internet e Locale via Internet.

## Português (PT-BR)
- **STORM 3DS 1.22.0:** Imagem nitida sem desfoque ou desvio de cor, altura total na horizontal mantendo proporcao original, molduras HD em retrato e paisagem, AMD FSR 3.1 (Super Quality 80%), bloqueio mutuo de opcoes conflitantes, BIOS embutidos e multiplayer Local, LAN, Internet e Local pela Internet.

## Bahasa Indonesia (ID)
- **STORM 3DS 1.22.0:** Tampilan tajam tanpa blur atau pergeseran warna, tinggi layar penuh di lanskap dengan rasio asli, bezel HD potret & lanskap, AMD FSR 3.1 (Super Quality 80%), penguncian otomatis pengaturan bentrok, BIOS terintegrasi, serta multipemain Lokal, LAN, Internet, dan Lokal via Internet.

## 日本語 (JA)
- **STORM 3DS 1.22.0:** 滲み・色ずれゼロの鮮明映像、横向きフルハイト表示 (元アスペクト比維持)、縦横高精細スタジオベゼル、AMD FSR 3.1 (Super Quality 80%)、競合設定の相互ロック、BIOS内蔵、ローカル・LAN・インターネット・インターネット経由ローカルマルチプレイに対応しました。

## 한국어 (KO)
- **STORM 3DS 1.22.0:** 흐림 및 색상 왜곡 없는 선명한 화질, 원본 비율 유지 가로 전체 높이, 가로/세로 고해상도 베젤, AMD FSR 3.1 (Super Quality 80%), 충돌 설정 상호 잠금, BIOS 내장, 로컬/LAN/인터넷/인터넷 경유 로컬 멀티플레이를 지원합니다.

## 简体中文 (ZH-Hans)
- **STORM 3DS 1.22.0:** 清晰无模糊、无偏色画面输出，横屏全高保持原始比例，横竖屏高分辨率边框，AMD FSR 3.1（80% 超级质量），冲突设置自动互斥锁定，内置 BIOS，以及本地、局域网、互联网与互联网联机隧道多人模式。

## हिन्दी (HI)
- **STORM 3DS 1.22.0:** बिना धुंधलापन व रंग बदलाव के स्पष्ट वीडियो, मूल अनुपात में पूर्ण ऊंचाई लैंडस्केप, पोर्ट्रेट/लैंडस्केप HD बेज़ेल, AMD FSR 3.1 (Super Quality 80%), परस्पर विरोधी सेटिंग लॉक, एम्बेडेड BIOS और लोकल, LAN, इंटरनेट व इंटरनेट-द्वारा-लोकल मल्टीप्लेयर।

---

# STORM 3DS 1.21.9

## Русский (RU)
- **Управление геймпадом:** улучшено определение любых физических контроллеров и добавлено плавное скрытие экранного оверлея с сохранением горячих клавиш.

## English (EN)
- **Controller Overlay Fade:** improved physical gamepad detection across controller types and added smooth overlay fade while preserving hotkeys.

## Español (ES)
- **STORM 3DS 1.21.9:** Actualizacion de estabilidad, ocultacion suave de controles con gamepad y escalado de resolucion real.

## Français (FR)
- **STORM 3DS 1.21.9:** Mise a jour de stabilite, masquage fluide de l'overlay avec manette et mise a l'echelle de resolution.

## Deutsch (DE)
- **STORM 3DS 1.21.9:** Stabilitaetsupdate mit sanftem Controller-Overlay-Fade und echter Aufloesungsskalierung.

## Italiano (IT)
- **STORM 3DS 1.21.9:** Aggiornamento stabilita con dissolvenza fluida dell'overlay con gamepad e scaling reale della risoluzione.

## Português (PT)
- **STORM 3DS 1.21.9:** Atualizacao de estabilidade com ocultacao suave do overlay com controle e escala de resolucao real.

## Bahasa Indonesia (ID)
- **STORM 3DS 1.21.9:** Pembaruan stabilitas dengan transisi sembunyi kontrol halus saat gamepad terhubung dan skala resolusi penuh.

## 日本語 (JA)
- **STORM 3DS 1.21.9:** 映像描画の安定化、ゲームパッド接続時のオーバーレイ滑らかフェード、解像度スケーリング動作を改善しました。

## 한국어 (KO)
- **STORM 3DS 1.21.9:** 영상 갱신 안정화, 게임패드 연결 시 오버레이 부드러운 페이드 및 해상도 스케일링 동작을 개선했습니다.

## 简体中文 (ZH)
- **STORM 3DS 1.21.9:** 修复画面刷新与渲染问题，新增手柄连接平滑淡出并完善全平台分辨率缩放功能。

## हिन्दी (HI)
- **STORM 3DS 1.21.9:** वीडियो रेंडरिंग स्थिरता, गेमपैड कनेक्ट होने पर स्मूद ओवरले फेड और पूर्ण रिज़ॉल्यूशन स्केलिंग में सुधार।
# STORM 3DS 1.21.8

## Русский (RU)
- **Закреплена благодарность master1274 (4PDA):** добавлен приоритетный пункт в разделе благодарностей с прямой ссылкой на профиль 4PDA на всех 12 языках.
- **Обложки SGW, поворот экрана и кнопки:** исправлено кодирование пробелов в URL обложек STORM GAMES WORLD, синхронизирован Vulkan swapchain при повороте без смещения кадра и увеличены кнопки и крестовина под палец.

## English (EN)
- **Pinned Credit for master1274 (4PDA):** highlighted tester contribution first in Credits with a direct 4PDA profile link across all 12 languages.
- **SGW Covers, Rotation & Controls:** fixed %20 URL encoding for cover images, fixed Vulkan swapchain transform resize on screen rotation, and enlarged face buttons and landscape D-Pad.

## Español (ES)
- **STORM 3DS 1.21.8:** Credito prioritario a master1274 (4PDA) y Actualizacion de rendimiento, portadas de STORM GAMES WORLD, rotacion de pantalla, botones comodos y nombres completos de plataformas.

## Français (FR)
- **STORM 3DS 1.21.8:** Remerciements prioritaires a master1274 (4PDA) et Mise a jour des performances, jaquettes STORM GAMES WORLD, rotation de l'ecran, boutons tactiles agrandis et noms complets des plateformes.

## Deutsch (DE)
- **STORM 3DS 1.21.8:** Danksagung an master1274 (4PDA) angepinnt; Leistungsverbesserungen, STORM GAMES WORLD Cover, stabiler Bildschirm-Drehungs-Viewport, groessere Tasten und vollstaendige Plattformnamen.

## Italiano (IT)
- **STORM 3DS 1.21.8:** Ringraziamento a master1274 (4PDA) in primo piano; Miglioramenti delle prestazioni, copertine STORM GAMES WORLD, rotazione schermo stabile, tasti piu comodi e nomi completi delle piattaforme.

## Português (PT)
- **STORM 3DS 1.21.8:** Destaque para master1274 (4PDA) nos creditos; Melhorias de desempenho, capas STORM GAMES WORLD, rotacao de tela estavel, botoes maiores e nomes completos das plataformas.

## Bahasa Indonesia (ID)
- **STORM 3DS 1.21.8:** Penghargaan tersemat untuk master1274 (4PDA); Pembaruan performa, sampul STORM GAMES WORLD, rotasi layar stabil, ukuran tombol nyaman, dan nama platform lengkap.

## 日本語 (JA)
- **STORM 3DS 1.21.8:** クレジットに master1274 (4PDA) を固定追加。パフォーマンス改善、STORM GAMES WORLDカバー表示修正、画面回転時のビューポート安定化、ボタンサイズ最適化、プラットフォーム正式名称統一。

## 한국어 (KO)
- **STORM 3DS 1.21.8:** 크레딧에 master1274 (4PDA) 고정 추가. 성능 최적화, STORM GAMES WORLD 커버 표시 수정, 화면 회전 뷰포트 안정화, 버튼 크기 개선 및 정식 플랫폼 명칭 적용.

## 简体中文 (ZH)
- **STORM 3DS 1.21.8:** 致谢名单置顶 master1274 (4PDA)；性能优化、STORM GAMES WORLD封面加载修复、横竖屏旋转视口同步修复、触控按键尺寸优化以及完整平台名称统一。

## हिन्दी (HI)
- **STORM 3DS 1.21.8:** श्रेय में master1274 (4PDA) पिन किया गया; प्रदर्शन सुधार, STORM GAMES WORLD कवर लोडिंग, स्क्रीन रोटेशन व्यूपोर्ट फिक्स, बड़े टच बटन और पूर्ण प्लेटफ़ॉर्म नाम।
# STORM 3DS 1.21.7

## Русский (RU)
- исправлены текстуры Vulkan и стартовое окно, добавлен Virtual Boy и >=10 3D-скинов на платформу, скрыта по умолчанию кнопка перевода с новой иконкой.

## English (EN)
- fixed Vulkan textures and startup window size, added Virtual Boy with >=10 3D skins per platform, hid Translate hotkey by default with unified icon.

## Español (ES)
- Correcciones de plataformas, >=10 skins 3D por sistema, overlays sin solapamiento, perfiles STORM COMPILER unificados y botón de traducción oculto por defecto.

## Français (FR)
- Correctifs par plateforme, >=10 habillages 3D par système, overlays sans chevauchement, profils STORM COMPILER unifiés et bouton Traduire masqué par défaut.

## Deutsch (DE)
- Plattform-Korrekturen, >=10 3D-Skins pro System, überlappungsfreie Overlays, einheitliche STORM COMPILER Profile und standardmäßig ausgeblendete Übersetzen-Taste.

## Italiano (IT)
- Correzioni per piattaforma, >=10 skin 3D per sistema, overlay senza sovrapposizioni, profili STORM COMPILER unificati e tasto Traduci nascosto di default.

## Português (PT)
- Correções de plataforma, >=10 skins 3D por sistema, overlays sem sobreposição, perfis STORM COMPILER unificados e botão Traduzir oculto por padrão.

## Bahasa Indonesia (ID)
- Perbaikan platform, >=10 skin 3D per sistem, overlay tanpa tumpang tindih, profil STORM COMPILER terpadu, dan tombol Terjemahkan tersembunyi bawaan.

## 日本語 (JA)
- 各プラットフォーム修正、システム毎10種以上の3Dスキン、重なりのないオーバーレイ、統一STORM COMPILERプロファイル、翻訳ボタン標準非表示化を実装。

## 한국어 (KO)
- 플랫폼별 수정, 시스템당 10개 이상 3D 스킨, 겹침 없는 오버레이, 통합 STORM COMPILER 프로필 및 번역 버튼 기본 숨김 적용.

## 简体中文 (ZH)
- 各平台修复、每系统至少10款3D外观、无重叠按键布局、统一STORM COMPILER配置及默认隐藏翻译按钮。

## हिन्दी (HI)
- प्लेटफॉर्म सुधार, प्रति सिस्टम >=10 3D स्किन, बिना ओवरलैप ओवरले, एकीकृत STORM COMPILER प्रोफाइल और डिफ़ॉल्ट रूप से छिपा अनुवाद बटन।
