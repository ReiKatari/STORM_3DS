# STORM 3DS 1.25.5

## Русский (RU)
- **Стабильность Android 13 и доступ к файлам (E301):** запрос доступа ко всем файлам переведён на отложенный закрываемый диалог на 12 языках с надёжной фиксацией флага (`storage_all_files_prompted`), защитой `FLAG_ACTIVITY_NO_HISTORY`, перехватом `ActivityNotFoundException`, безопасным ограничением `READ_EXTERNAL_STORAGE` до Android 12 и отложенным полноэкранным режимом.
- **Аутентичные ТВ-таблицы и живой фон (E302, E307):** обновлены таблицы калибровки (`ТИТ-0249`, `УЭИТ-0167`, `SMPTE RP 219`, `Philips PM5544`, `EBU`, `Telefunken FuBK`, `RCA Indian Head` со встроенным изображением), убраны непрозрачные перекрытия в браузере игр и настройках для корректного отображения живого фона, добавлена мгновенная синхронизация переключателя при закрытии окна.
- **Исправление титров, экрана загрузки и фильтра MOD (E303, E304, E306):** очищены ошибочные упоминания сторонних проектов в документации, добавлена карточка сканирования библиотеки, выровнены кнопки пустого экрана, удалён дублирующийся пункт `[MOD]`.
- **Точное сопоставление версий и загрузка SGW (E305):** объединены списки переводов платформ и общего обзора с сохранением хэшей (`md5`, `crc`, `chdSha1`), размеров и идентификаторов релизов, добавлено чтение SHA-1 из заголовка CHD версии 5, обновлён приоритет адресов загрузки (`/dl/<releaseId>`), добавлена очистка устаревших файлов `.part` и проверка размера.
- **Двухступенчатая стереопанорама (E308):** обновлён DSP-процессор до двухступенчатой схемы (расширение M/S с якорем моно-баса + моно-совместимый псевдостерео декоррелятор), добавлено живое обновление и полная форма `"Выключено"`.

## English (EN)
- **Android 13 Storage Stability (E301):** replaced synchronous storage permission redirects with a post-frame dismissible 12-locale dialog, committed `storage_all_files_prompted`, `FLAG_ACTIVITY_NO_HISTORY`, `ActivityNotFoundException` handling, `READ_EXTERNAL_STORAGE` maxSdk 32 guard, and deferred immersive mode.
- **Authentic TV Calibration Cards & Live Background (E302, E307):** deployed authentic broadcast test cards including embedded `RCA Indian Head` WebP and `TIT-0249`, removed opaque wrappers in Browser and Settings so live TV background shines through, persisted both toggle and mode, and synced the switch immediately on dialog dismiss.
- **Credits, Scan State & MOD Filter Cleanup (E303, E304, E306):** cleaned documentation attributions, added centered `ScanningLibraryCard` and balanced onboarding buttons, and removed the duplicate `[MOD]` dropdown entry.
- **SGW Version Matching & Download Hardening (E305):** merged per-platform and overview translations preserving `md5`, `crc`, `chdSha1`, sizes, and release IDs, added CHD v5 header SHA-1 reader, prioritized `/dl/<releaseId>` downloads, cleared stale `.part` files on release change, and verified downloaded byte size.
- **Dual-Stage Stereo Panorama DSP (E308):** upgraded `StormAudioStereoPanorama.hpp` to dual-stage M/S + mono-compatible decorrelator with live sample-rate reset and immediate UI updates.

## Español (ES)
- **STORM 3DS 1.25.5:** Dialogo pospuesto de acceso a archivos en Android 13 (12 idiomas), cartas de ajuste TV autenticas con fondo en vivo en biblioteca y ajustes, limpieza de creditos y filtro `[MOD]` duplicado, fusion de traducciones SGW con lector SHA-1 CHD v5 y verificacion de tamano, y DSP estereo panorama de doble etapa.

## Français (FR)
- **STORM 3DS 1.25.5:** Dialogue differe d'acces aux fichiers sur Android 13 (12 langues), mires TV authentiques et arriere-plan actif dans la bibliotheque et les parametres, nettoyage des credits et du doublon `[MOD]`, fusion SGW avec lecteur SHA-1 CHD v5 et verification de taille, et DSP panorama stereo double etage.

## Deutsch (DE)
- **STORM 3DS 1.25.5:** Verzoegerter Dateizugriffsdialog fuer Android 13 (12 Sprachen), authentische TV-Testbilder mit Live-Hintergrund in Bibliothek und Einstellungen, bereinigte Danksagungen und doppelter `[MOD]`-Eintrag, SGW-Zusammenfuehrung mit CHD-v5-SHA-1-Leser und Groessenpruefung sowie zweistufiger Stereopanorama-DSP.

## Italiano (IT)
- **STORM 3DS 1.25.5:** Finestra posticipata per l'accesso ai file su Android 13 (12 lingue), monoscopi TV autentici con sfondo attivo in libreria e impostazioni, crediti ripuliti e duplicato `[MOD]` rimosso, unione cataloghi SGW con lettore SHA-1 CHD v5 e controllo dimensioni, e DSP panorama stereo a doppio stadio.

## Português (PT-BR)
- **STORM 3DS 1.25.5:** Dialogo adiado de acesso a arquivos no Android 13 (12 idiomas), cartas de calibracao TV autenticas com fundo ativo na biblioteca e configuracoes, creditos revisados e duplicata `[MOD]` removida, mesclagem SGW com leitor SHA-1 CHD v5 e validacao de tamanho, e DSP panorama estereo de dois estagios.

## Bahasa Indonesia (ID)
- **STORM 3DS 1.25.5:** Dialog akses file tertunda untuk Android 13 (12 bahasa), pola kalibrasi TV autentik dengan latar aktif di pustaka dan pengaturan, pembersihan kredit dan duplikat `[MOD]`, penggabungan SGW dengan pembaca SHA-1 CHD v5 dan verifikasi ukuran, serta DSP panorama stereo dua tahap.

## 日本語 (JA)
- **STORM 3DS 1.25.5:** Android 13向けファイルアクセス確認ダイアログの遅延表示(12言語)、本物のTV調整パターンとライブ背景表示、クレジット整理と重複`[MOD]`項目の削除、SGW翻訳統合とCHD v5 SHA-1読み取り・サイズ検証、2段ステレオパノラマDSPを実装しました。

## 한국어 (KO)
- **STORM 3DS 1.25.5:** Android 13 파일 접근 지연 대화상자(12개 언어), 정품 TV 테스트 카드 및 라이브러리/설정 라이브 배경, 크레딧 정리 및 중복 `[MOD]` 제거, SGW 번역 병합 및 CHD v5 SHA-1 판독/크기 검증, 2단계 스테레오 파노라마 DSP를 적용했습니다.

## 简体中文 (ZH-Hans)
- **STORM 3DS 1.25.5:** Android 13 延迟文件权限弹窗（12 语言）、真实广播电视测试卡与实时背景、清理署名及重复 `[MOD]` 选项、合并 SGW 翻译并支持 CHD v5 SHA-1 读取与大小校验，以及双阶立体声全景 DSP。

## हिन्दी (HI)
- **STORM 3DS 1.25.5:** Android 13 के लिए स्थगित फ़ाइल एक्सेस संवाद (12 भाषाएँ), प्रामाणिक टीवी टेस्ट कार्ड और लाइव पृष्ठभूमि, क्रेडिट सुधार व डुप्लिकेट `[MOD]` विकल्प हटाना, CHD v5 SHA-1 रीडर व आकार सत्यापन सहित SGW मर्ज, और डुअल-स्टेज स्टीरियो पैनोरमा DSP जोड़ा गया।
