# Third-Party Notices - STORM 3DS

**STORM 3DS** incorporates or interacts with open-source software, emulation cores, libraries, standards, and utilities developed by their respective authors. All trademarks and copyrights belong to their respective owners.

## Attributed Components and Upstream Projects

### Ядра эмуляции и референсы

- **[Citra Emulator](https://citra-emu.org/)** - оригинальный открытый эмулятор Nintendo 3DS, на чьем фундаменте выросла вся экосистема эмуляции 3DS.
- **[Citra MMJ](https://github.com/weihuoya/citra)** (**weihuoya**) - спидхаки мобильной производительности (`FMV Hack`, `Skip Slow Draw`, `Skip Texture Copy`), алгоритм сканирования виртуальной памяти для поиска читов и база читов/игровых ID (`cheats`, `3dstdb`).
- **[AzaharPlus](https://github.com/AzaharPlus/AzaharPlus)**, **Lime3DS** и **Mandarine** - улучшения совместимости расшифровки зашифрованных образов ROM/NCCH/CIA (`boot9`, `aes_keys`, `seeddb`), поддержка старых форматов и сетевые улучшения.

### Форматы, архивы, аудио и образы

- **Эмуляторные библиотеки ядра и утилит 3DS**: **Dynarmic**, **Teakra**, **SoundTouch**, **Cubeb**, **Zstandard (`zstd`)**, **Crypto++**, **Boost**, **xxHash**, **libyuv**, **faad2**, **enet**, **Sirit**, **Google Oboe**, **Google ML Kit**, **Apache Commons Compress**, **junrar**, **XZ for Java**, **Coil** и **Markwon**.

### Шейдеры, графика и масштабирование

- **[Azahar Emulator](https://github.com/azahar-emu/azahar)** (команда Azahar и авторы объединения PabloMK7 + Lime3DS) - основное C++20 ядро эмуляции Nintendo 3DS, поддержка Z3DS, Artic Base, Bundle и современный Android Vulkan/GLES бэкенд.
- **[Borked3DS](https://github.com/Borked3DS/Borked3DS)** - интеграция оптимизатора шейдеров `SPIRV-Tools-opt` (`OptimizeSPIRV`) с валидацией и легализацией SPIR-V.
- **[librashader](https://github.com/SnowflakePowered/librashader)** (**SnowflakePowered**) - движок постобработки RetroArch `.slangp` шейдеров для Vulkan и OpenGL ES.
- **[SPIRV-Tools](https://github.com/KhronosGroup/SPIRV-Tools)** и **Khronos Vulkan SDK / Glslang / VMA** - компиляция, оптимизация и управление памятью Vulkan-шейдеров.

### Библиотеки, интерфейсные фреймворки и рантаймы

- **Rust, Tao, Wry, Axum, Tokio, WebView2, WASAPI, XInput, WebGL2:** авторы и сообщества соответствующих открытых проектов - основа нового настольного клиента Windows.
- **Jetpack Compose, AndroidX и Coil:** Google LLC и участники Coil - декларативный интерфейс Android и загрузка обложек.

### Драйверы GPU

- **[libadrenotools](https://github.com/bylaws/libadrenotools)** (**Bylaws / Bystander**) - безопасная загрузка пользовательских Turnip/Vulkan-драйверов на устройствах Qualcomm Adreno.

### Инструменты, сервисы и тестирование

- **master1274 (4PDA)** ([профиль 4PDA](https://4pda.to/forum/index.php?showuser=5042804)) - ценный вклад в тестирование, подробные отчеты об ошибках и предложения по улучшению.

## License Compliance

Upstream third-party components retain their original licenses (MIT, Apache-2.0, BSD, MPL-2.0, LGPL, or GPL as specified in their respective source trees and upstream repositories).
