<p align="center"><img src="logo.png" width="220" alt="STORM 3DS Logo" /></p>
<h1 align="center">STORM 3DS</h1>
<img src="https://img.shields.io/badge/Platform-Nintendo%203DS%20%2F%20Virtual%20Boy-00E5FF?style=flat-square" alt="Platform Nintendo 3DS / Virtual Boy" />
<img src="https://img.shields.io/badge/Core-Azahar%20%2F%20Dynarmic%20JIT-7B2CBF?style=flat-square" alt="Core Azahar / Dynarmic JIT" />
<img src="https://img.shields.io/badge/Android-10%2B%20(arm64--v8a%2C%20x86__64)-3DDC84?style=flat-square" alt="Android 10+" />
<img src="https://img.shields.io/badge/Desktop-Windows%2010%2F11%20x64%20(Qt6)-0078D6?style=flat-square" alt="Windows 10/11 x64 Qt6" />
<img src="https://img.shields.io/badge/Graphics-Vulkan%20%2F%20OpenGL%20ES%203.2-FF2E55?style=flat-square" alt="Graphics Vulkan / OpenGL ES 3.2" />
<img src="https://img.shields.io/badge/License-GPL--3.0--or--later-22C55E?style=flat-square" alt="License GPL-3.0-or-later" />

> Гибридный эмулятор Nintendo 3DS и Virtual Boy для Android 10+ и Windows x64 (Qt6) с Vulkan, OpenGL ES 3.2, SPIRV-Tools, librashader, 7 режимами стереоскопического 3D, 30 скинами, драйверами Turnip/PanVK, RetroAchievements и экранным AI-переводчиком.

**Версия:** `1.25.7` | **GitHub:** [ReiKatari/STORM_3DS](https://github.com/ReiKatari/STORM_3DS) | **Релизы:** [1.25.7](https://github.com/ReiKatari/STORM_3DS/releases/tag/1.25.7) | **STORM GAMES WORLD:** [STORM_3DS](https://stormgamesworld.ru/programs?repo=STORM_3DS) | **Конфиденциальность:** [PRIVACY_POLICY.md](PRIVACY_POLICY.md) | **Лицензии:** [LICENSES.md](LICENSES.md)

## О проекте

**STORM 3DS** - это бесплатный гибридный эмулятор с открытым исходным кодом для семейства консолей **Nintendo 3DS / New 3DS / 2DS** и **Virtual Boy** на **Android 10+ (API 29+)** и **Windows 10/11 (x64, Qt6)**. В основе проекта лежат **Azahar / Citra / Borked3DS**, ARM11 JIT **Dynarmic**, оптимизатор шейдеров **SPIRV-Tools**, конвейер **librashader (`.slangp`)**, менеджер драйверов **libadrenotools** и единый интерфейс семейства **STORM** на базе Jetpack Compose (Android) и Qt6 (Windows).

## Технологический стек

- **Языки**: Kotlin, C++20, C, Rust (librashader C-ABI)
- **Эмуляционное ядро**: Azahar / Citra / Borked3DS Core, Dynarmic ARM11 JIT, Teakra DSP LLE
- **Графика и шейдеры**: Vulkan 1.1+, OpenGL ES 3.2, SPIRV-Tools-opt, librashader (`.slangp`), Anime4K, Bicubic, ScaleForce, xBRZ, MMPX, 7 режимов стерео 3D
- **Драйверы GPU**: libadrenotools, Mesa Turnip, Freedreno, Qualcomm Adreno, ARM Mali PanVK (`malisx2`)
- **Аудио и сжатие**: Google Oboe (AAudio / OpenSL ES), Cubeb, SoundTouch, Dual-Stage Stereo Panorama DSP, Zstandard (zstd), Crypto++, xxHash, libyuv, FAAD2
- **UI и платформа**: Jetpack Compose, Material, Qt6 (Widgets / Multimedia / Concurrent), SDL2, Coil, Markwon
- **Сеть, читы и AI**: RetroAchievements (rcheevos), Pretendo / Nimbus, Artic Base, NetPlay, ENet, Google ML Kit OCR + TTS, RAM Cheat Finder, 3dstdb, Apache Commons Compress, junrar, XZ for Java

## Поддерживаемые платформы и форматы

| Платформа | Расширения и архивы | Ключи / Примечания |
| --- | --- | --- |
| **Nintendo 3DS / New 3DS** | `.3ds`, `.z3ds`, `.cci`, `.cxi`, `.app`, `.cia`, `.3dsx`, `.elf`, `.axf`, `.zcci`, `.zcxi`, `.zcia`, `.zdsx`, `.bcci`, `.bcxi`, `.bcia`, `.artic`, `.zip`, `.7z`, `.rar` | Автоустановка `.cia`/`.zcia`/`.bcia` через `CiaInstallWorker`; расшифровка с помощью `boot9.bin`, `keys.txt`, `aes_keys.txt`, `seeddb.bin` в `sysdata/` |
| **Virtual Boy** | `.vb`, `.vboy`, `.zip`, `.7z` | Поддержка стереоскопического 3D-вывода |

| Пакет релиза | Платформа | Описание |
| --- | --- | --- |
| `STORM_3DS_1.25.6.apk` | Android 10+ (`arm64-v8a`, `x86_64`) | Подписанный универсальный APK с Dynarmic JIT, Vulkan/GLES, `librashader`, драйверами Turnip/PanVK, 30 скинами и AI OCR+TTS |
| `STORM_3DS_1.25.6_Setup.exe` | Windows 10/11 (x64) | Подписанный установщик настольного клиента Qt6 |
| `STORM_3DS_1.25.6_Windows_x64.zip` | Windows 10/11 (x64) | Портативная сборка Windows x64 (Qt6 + SDL2) без установки в систему |

## Ключевые возможности

- **Полный набор форматов 3DS и шифрования**: 17 нативных и сжатых форматов (включая Z3DS, Bundle и Artic Base), фоновая распаковка `.zip`/`.7z`/`.rar` с LRU-очисткой, чтение SMDH-метаданных и загрузка обложек `Nintendo - Nintendo 3DS`.
- **Vulkan / OpenGL ES 3.2, SPIRV-Tools и `librashader`**: внутреннее разрешение `1x-10x`, текстурные фильтры (`Anime4K`, `Bicubic`, `ScaleForce`, `xBRZ`, `MMPX`), HD-текстуры, спидхаки Citra MMJ, менеджер драйверов Adreno/Turnip/PanVK (`malisx2`).
- **7 режимов стереоскопического 3D**: `Side-by-Side`, `Side-by-Side Full`, `Anaglyph (Dubois)`, `Interlaced`, `Reverse Interlaced`, `Cardboard VR` и гироскопический `Gyro Parallax` с живым слайдером глубины `0..100` и опцией `Disable Right Eye Render`.
- **Аутентичная эргономика и 30 скинов**: экраны `5:3` (`400x240`) и `4:3` (`320x240`), поддержка внешнего дисплея, аналоговый `Circle Pad` и `C-Stick`, `ZL`/`ZR`/`HOME`, 34 стиля кнопок, 30 скинов Nintendo 3DS / 2DS, защита `bezelInvariantRail` и корректная геометрия окон Qt6 (`<=1140x680`).
- **Быстрые сохранения, Rewind, читы и онлайн**: SIMD `diff_segment_64` + Zstd `Rewind`, нативный поиск читов `RAM Cheat Finder` + база MMJ/`3dstdb`, **Amiibo**, **Artic Base**, **Pretendo / Nimbus**, **NetPlay**, **RetroAchievements** (уникальный `User-Agent`, токены в Android Keystore `AES/GCM`) и живой AI-переводчик OCR + TTS.
- **Единое хранилище и 12 языков**: `/storage/emulated/0/STORM 3DS/` со всеми 13 стандартными подпапками (`bios`, `saves`, `states`, `cheats`, `covers`, `screenshots`, `shaders`, `bezels`, `roms`, `logs`, `settings`, `drivers`, `cache`) и безопасным откатом Scoped Storage; единые диалоги `StormModalDialog`/`WatermelonAlertDialog`, кэш `std::exp` в `StormAudioStereoPanorama.hpp` и 12 языков интерфейса.

## Инструкция по использованию и горячие клавиши

### Быстрый старт (Android и Windows)
1. Запустите **STORM 3DS** и выберите папку с ROM-образами (`.3ds`, `.cci`, `.cxi`, `.cia`, `.z3ds`, `.3dsx`) или поместите их в `/storage/emulated/0/STORM 3DS/roms/`.
2. Для зашифрованных образов импортируйте `boot9.bin`, `aes_keys.txt` и `seeddb.bin` в `sysdata/` через меню настроек 3DS.
3. Выберите графический бэкенд, драйвер Vulkan, пресет `.slangp`, режим стерео-3D и профиль ARM11 JIT Dynarmic в **Настройках** или меню паузы.
4. Для обновлений и DLC формата `.cia`/`.zcia`/`.bcia` откройте файл напрямую - `CiaInstallWorker` установит пакет автоматически.

### Горячие клавиши (Windows Qt6)
- **Управление**: настраиваемая клавиатура и геймпады **SDL2 / XInput** (`Circle Pad`, `C-Stick`, `D-Pad`, `A/B/X/Y/L/R/ZL/ZR`)
- **`F5` / `F8`** - Быстрое сохранение / Быстрая загрузка (Quick Save / Quick Load)
- **`Esc`** - Открыть / закрыть меню паузы или полноэкранный режим
- **`F11`** - Полноэкранный режим
- **`F12`** - Сохранить скриншот

## Сборка из исходного кода

### Требования
- **Android**: JDK 21, Android SDK 36 (`compileSdk = 36`, `minSdk = 29`), NDK `28.0.13004108`, CMake `3.22.1+`, Ninja, Rust (`aarch64-linux-android`, `x86_64-linux-android`)
- **Windows x64**: Visual Studio / MSVC, CMake, Ninja, Windows SDK 10.0, Qt 6 (`Widgets`, `Multimedia`, `Concurrent`, `LinguistTools`), SDL2

### Команды сборки
```bash
git clone --recursive https://github.com/ReiKatari/STORM_3DS.git
cd STORM_3DS

# 1. Низконагруженная релизная сборка Android APK
./gradlew assembleGitHubProdRelease --max-workers=2 -Dorg.gradle.priority=low

# 2. Настольный клиент Windows x64 (Qt6)
cmake -S core -B core/build_win -G Ninja -DCMAKE_BUILD_TYPE=Release
cmake --build core/build_win --parallel 4
```

## Благодарности и открытые проекты (Credits)

- **master1274 (4PDA)** ([профиль 4PDA](https://4pda.to/forum/index.php?showuser=5042804)) - ценный вклад в тестирование, подробные отчеты об ошибках и предложения по улучшению.
- **[Azahar Emulator](https://github.com/azahar-emu/azahar)** (команда Azahar и авторы объединения PabloMK7 + Lime3DS) - основное C++20 ядро эмуляции Nintendo 3DS, поддержка Z3DS, Artic Base, Bundle и современный Android Vulkan/GLES бэкенд.
- **[Citra Emulator](https://citra-emu.org/)** - оригинальный открытый эмулятор Nintendo 3DS, на чьем фундаменте выросла вся экосистема эмуляции 3DS.
- **[Citra MMJ](https://github.com/weihuoya/citra)** (**weihuoya**) - спидхаки мобильной производительности (`FMV Hack`, `Skip Slow Draw`, `Skip Texture Copy`), алгоритм сканирования виртуальной памяти для поиска читов и база читов/игровых ID (`cheats`, `3dstdb`).
- **[Borked3DS](https://github.com/Borked3DS/Borked3DS)** (релиз `2025.01.23` и команда Borked3DS) - интеграция оптимизатора шейдеров `SPIRV-Tools-opt` (`OptimizeSPIRV`) с валидацией и легализацией SPIR-V.
- **[AzaharPlus](https://github.com/AzaharPlus/AzaharPlus)**, **Lime3DS** и **Mandarine** - улучшения совместимости расшифровки зашифрованных образов ROM/NCCH/CIA (`boot9`, `aes_keys`, `seeddb`), поддержка старых форматов и сетевые улучшения.
- **[librashader](https://github.com/SnowflakePowered/librashader)** (**SnowflakePowered**) - движок постобработки RetroArch `.slangp` шейдеров для Vulkan и OpenGL ES.
- **[SPIRV-Tools](https://github.com/KhronosGroup/SPIRV-Tools)** и **Khronos Vulkan SDK / Glslang / VMA** - компиляция, оптимизация и управление памятью Vulkan-шейдеров.
- **[libadrenotools](https://github.com/bylaws/libadrenotools)** (**Bylaws / Bystander**) - безопасная загрузка пользовательских Turnip/Vulkan-драйверов на устройствах Qualcomm Adreno.
- **Эмуляторные библиотеки ядра и утилит 3DS**: **Dynarmic**, **Teakra**, **SoundTouch**, **Cubeb**, **Zstandard (`zstd`)**, **Crypto++**, **Boost**, **xxHash**, **libyuv**, **faad2**, **enet**, **Sirit**, **Google Oboe**, **Google ML Kit**, **Apache Commons Compress**, **junrar**, **XZ for Java**, **Qt6**, **SDL2**, **Coil** и **Markwon**.

## Лицензия, конфиденциальность и информация о бесплатности

**STORM 3DS** - 100% бесплатный некоммерческий проект с открытым исходным кодом: реклама, платные подписки, скрытая монетизация и телеметрия полностью отсутствуют. Исходный код распространяется под лицензией **GPL-3.0-or-later** ([LICENSE](LICENSE)).

- Политика конфиденциальности: [PRIVACY_POLICY.md](PRIVACY_POLICY.md)
- Сторонние лицензии и компоненты: [LICENSES.md](LICENSES.md)
- Официальная страница проекта: [stormgamesworld.ru/programs?repo=STORM_3DS](https://stormgamesworld.ru/programs?repo=STORM_3DS)
