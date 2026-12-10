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
