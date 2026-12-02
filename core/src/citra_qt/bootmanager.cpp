// Copyright 2014-2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

#include <algorithm>
#include <array>
#include <chrono>
#include <cmath>
#include <cstring>
#include <thread>
#ifdef _WIN32
#include <windows.h>
#endif
#include <QApplication>
#include <QFileInfo>
#include <QHBoxLayout>
#include <QKeyEvent>
#include <QMessageBox>
#include <QMetaObject>
#include <QPaintEvent>
#include <QPainter>
#include <QWindow>
#include <fmt/format.h>
#include "audio_core/sink.h"
#include "audio_core/sink_details.h"
#include "citra_qt/bootmanager.h"
#include "citra_qt/citra_qt.h"
#include "citra_qt/storm_bezel_overlay.h"
#include "citra_qt/util/util.h"
#include "common/color.h"
#include "common/file_util.h"
#include "common/microprofile.h"
#include "common/scm_rev.h"
#include "common/settings.h"
#include "common/swap.h"
#include "common/thread.h"
#include "core/3ds.h"
#include "core/core.h"
#include "core/frontend/framebuffer_layout.h"
#include "core/frontend/input.h"
#include "core/loader/loader.h"
#include "core/perf_stats.h"
#include "input_common/keyboard.h"
#include "input_common/main.h"
#include "input_common/motion_emu.h"
#include "video_core/custom_textures/custom_tex_manager.h"
#include "video_core/gpu.h"
#include "video_core/renderer_base.h"
#include "video_core/renderer_software/renderer_software.h"
#include "virtualboy/vb_core.h"
#include "virtualboy/vb_rom_info.h"
#include "virtualboy/vb_stereo_presenter.h"

#ifdef ENABLE_OPENGL
// clang-format off
#include <glad/glad.h> // Must be included first
// clang-format on
#include <QOffscreenSurface>
#include <QOpenGLContext>
#include <QThread>
#endif

#if defined(__APPLE__)
#include "util/metal_util.h"
#elif !defined(WIN32)
#include <qpa/qplatformnativeinterface.h>
#endif

static Frontend::WindowSystemType GetWindowSystemType();

EmuThread::EmuThread(Core::System& system_, Frontend::GraphicsContext& core_context)
    : system{system_}, core_context(core_context) {}

EmuThread::~EmuThread() = default;

static GMainWindow* GetMainWindow() {
    const auto widgets = qApp->topLevelWidgets();
    for (QWidget* w : widgets) {
        if (GMainWindow* main = qobject_cast<GMainWindow*>(w)) {
            return main;
        }
    }

    return nullptr;
}

void EmuThread::run() {
    MicroProfileOnThreadCreate("EmuThread");
    const auto scope = core_context.Acquire();

    if (Settings::values.custom_textures && Settings::values.preload_textures) {
        emit LoadProgress(VideoCore::LoadCallbackStage::Preload, 0, 0, "");
        system.CustomTexManager().PreloadTextures(
            stop_run,
            [this](VideoCore::LoadCallbackStage stage, std::size_t value, std::size_t total,
                   const std::string& object) { emit LoadProgress(stage, value, total, object); });
    }

    system.GPU().Renderer().Rasterizer()->SetSwitchDiskResourcesCallback(
        [this](VideoCore::LoadCallbackStage stage, std::size_t value, std::size_t total,
               const std::string& object) {
            emit SwitchDiskResources(stage, value, total, object);
        });

    emit LoadProgress(VideoCore::LoadCallbackStage::Prepare, 0, 0, "");

    u64 program_id{};
    system.GetAppLoader().ReadProgramId(program_id);
    system.GPU().ApplyPerProgramSettings(program_id);

    system.GPU().Renderer().Rasterizer()->LoadDefaultDiskResources(
        stop_run,
        [this](VideoCore::LoadCallbackStage stage, std::size_t value, std::size_t total,
               const std::string& object) { emit LoadProgress(stage, value, total, object); });

    emit LoadProgress(VideoCore::LoadCallbackStage::Complete, 0, 0, "");

    core_context.MakeCurrent();

    if (system.frame_limiter.IsFrameAdvancing()) {
        // Usually the loading screen is hidden after the first frame is drawn. In this case
        // we hide it immediately as we need to wait for user input to start the emulation.
        emit HideLoadingScreen();
        system.frame_limiter.WaitOnce();
    }

    system.RegisterCoreLoopThreadId();

    // Holds whether the cpu was running during the last iteration,
    // so that the DebugModeLeft signal can be emitted before the
    // next execution step.
    bool was_active = false;
    while (!stop_run) {
        if (running) {
            if (!was_active)
                emit DebugModeLeft();

            const Core::System::ResultStatus result = system.RunLoop();
            if (result == Core::System::ResultStatus::ShutdownRequested) {
                // Notify frontend we shutdown
                emit ErrorThrown(result, "");
                // End emulation execution
                break;
            }
            if (result != Core::System::ResultStatus::Success) {
                this->SetRunning(false);
                emit ErrorThrown(result, system.GetStatusDetails());
            }

            was_active = running || exec_step;
            if (!was_active && !stop_run)
                emit DebugModeEntered();
        } else if (exec_step) {
            if (!was_active)
                emit DebugModeLeft();

            exec_step = false;
            [[maybe_unused]] const Core::System::ResultStatus result = system.SingleStep();
            emit DebugModeEntered();
            yieldCurrentThread();

            was_active = false;
        } else {
            std::unique_lock lock{running_mutex};
            running_cv.wait(lock, [this] { return IsRunning() || exec_step || stop_run; });
        }
    }

    // Shutdown the core emulation
    system.Shutdown();

#if MICROPROFILE_ENABLED
    MicroProfileOnThreadExit();
#endif
}

#ifdef ENABLE_OPENGL
static std::unique_ptr<QOpenGLContext> CreateQOpenGLContext(bool gles) {
    QSurfaceFormat format;
    if (gles) {
        format.setRenderableType(QSurfaceFormat::RenderableType::OpenGLES);
        format.setVersion(3, 2);
    } else {
        format.setRenderableType(QSurfaceFormat::RenderableType::OpenGL);
        format.setVersion(4, 3);
    }
    format.setProfile(QSurfaceFormat::CoreProfile);

    if (Settings::values.renderer_debug) {
        format.setOption(QSurfaceFormat::FormatOption::DebugContext);
    }

    // TODO: expose a setting for buffer value (ie default/single/double/triple)
    format.setSwapBehavior(QSurfaceFormat::DefaultSwapBehavior);
    format.setSwapInterval(0);

    auto context = std::make_unique<QOpenGLContext>();
    context->setFormat(format);
    if (!context->create()) {
        LOG_ERROR(Frontend, "Unable to create OpenGL context with GLES = {}", gles);
        return nullptr;
    }
    return context;
}

class OpenGLSharedContext : public Frontend::GraphicsContext {
public:
    /// Create the original context that should be shared from
    explicit OpenGLSharedContext() {
        // First, try to create a context with the requested type.
        context = CreateQOpenGLContext(Settings::values.use_gles.GetValue());
        if (context == nullptr) {
            // On failure, fall back to context with flipped type.
            context = CreateQOpenGLContext(!Settings::values.use_gles.GetValue());
            if (context == nullptr) {
                LOG_ERROR(Frontend, "Unable to create any OpenGL context.");
            }
        }

        offscreen_surface = std::make_unique<QOffscreenSurface>(nullptr);
        offscreen_surface->setFormat(context->format());
        offscreen_surface->create();
        surface = offscreen_surface.get();
    }

    /// Create the shared contexts for rendering and presentation
    explicit OpenGLSharedContext(QOpenGLContext* share_context, QSurface* main_surface) {

        // disable vsync for any shared contexts
        auto format = share_context->format();
        format.setSwapInterval(0);

        context = std::make_unique<QOpenGLContext>();
        context->setShareContext(share_context);
        context->setFormat(format);
        if (!context->create()) {
            LOG_ERROR(Frontend, "Unable to create shared OpenGL context");
        }

        surface = main_surface;
    }

    ~OpenGLSharedContext() {
        OpenGLSharedContext::DoneCurrent();
    }

    bool IsGLES() override {
        return context->format().renderableType() == QSurfaceFormat::RenderableType::OpenGLES;
    }

    void SwapBuffers() override {
        context->swapBuffers(surface);
    }

    void MakeCurrent() override {
        // We can't track the current state of the underlying context in this wrapper class because
        // Qt may make the underlying context not current for one reason or another. In particular,
        // the WebBrowser uses GL, so it seems to conflict if we aren't careful.
        // Instead of always just making the context current (which does not have any caching to
        // check if the underlying context is already current) we can check for the current context
        // in the thread local data by calling `currentContext()` and checking if its ours.
        if (QOpenGLContext::currentContext() != context.get()) {
            context->makeCurrent(surface);
        }
    }

    void DoneCurrent() override {
        if (QOpenGLContext::currentContext() == context.get()) {
            context->doneCurrent();
        }
    }

    QOpenGLContext* GetShareContext() const {
        return context.get();
    }

private:
    // Avoid using Qt parent system here since we might move the QObjects to new threads
    // As a note, this means we should avoid using slots/signals with the objects too
    std::unique_ptr<QOpenGLContext> context;
    std::unique_ptr<QOffscreenSurface> offscreen_surface{};
    QSurface* surface;
};
#endif

class DummyContext : public Frontend::GraphicsContext {};

class RenderWidget : public QWidget {
public:
    RenderWidget(GRenderWindow* parent) : QWidget(parent) {
        setMouseTracking(true);
        update();
    }

    virtual ~RenderWidget() = default;
};

#ifdef ENABLE_OPENGL
class OpenGLRenderWidget : public RenderWidget {
public:
    explicit OpenGLRenderWidget(GRenderWindow* parent, Core::System& system_, bool is_secondary)
        : RenderWidget(parent), system(system_), is_secondary(is_secondary) {
        setAttribute(Qt::WA_NativeWindow);
        setAttribute(Qt::WA_PaintOnScreen);
        if (GetWindowSystemType() == Frontend::WindowSystemType::Wayland) {
            setAttribute(Qt::WA_DontCreateNativeAncestors);
        }
        windowHandle()->setSurfaceType(QWindow::OpenGLSurface);
    }

    ~OpenGLRenderWidget() override {
        StopPresenting();
    }

    void SetContext(std::unique_ptr<Frontend::GraphicsContext>&& context_) {
        context = std::move(context_);
    }

    void StartPresenting() {
        if (present_thread || !QOpenGLContext::supportsThreadedOpenGL()) {
            return;
        }
        QOpenGLContext* gl_context =
            static_cast<OpenGLSharedContext*>(context.get())->GetShareContext();
        QThread* gui_thread = QThread::currentThread();
        stop_presenting = false;
        present_thread.reset(QThread::create([this, gl_context, gui_thread] {
            Common::SetCurrentThreadName(is_secondary ? "SecondaryPresent" : "Present");
            while (!stop_presenting) {
                if (!Present()) {
                    std::this_thread::sleep_for(std::chrono::milliseconds(10));
                }
            }
            context->DoneCurrent();
            gl_context->moveToThread(gui_thread);
        }));
        gl_context->moveToThread(present_thread.get());
        present_thread->start();
    }

    void StopPresenting() {
        if (!present_thread) {
            return;
        }
        stop_presenting = true;
        present_thread->wait();
        present_thread.reset();
        update();
    }

    bool Present() {
        if (!isVisible()) {
            return false;
        }
        if (!system.IsPoweredOn()) {
            return false;
        }
        context->MakeCurrent();
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, 0);
        system.GPU().Renderer().TryPresent(100, is_secondary);
        context->SwapBuffers();
        return true;
    }

    void paintEvent(QPaintEvent* event) override {
        if (present_thread) {
            return;
        }
        Present();
        update();
    }

    QPaintEngine* paintEngine() const override {
        return nullptr;
    }

private:
    std::unique_ptr<Frontend::GraphicsContext> context{};
    std::unique_ptr<QThread> present_thread;
    std::atomic<bool> stop_presenting{false};
    Core::System& system;
    bool is_secondary;
};
#endif

#ifdef ENABLE_VULKAN
class VulkanRenderWidget : public RenderWidget {
public:
    explicit VulkanRenderWidget(GRenderWindow* parent) : RenderWidget(parent) {
        setAttribute(Qt::WA_NativeWindow);
        setAttribute(Qt::WA_PaintOnScreen);
        if (GetWindowSystemType() == Frontend::WindowSystemType::Wayland) {
            setAttribute(Qt::WA_DontCreateNativeAncestors);
        }
#ifdef __APPLE__
        windowHandle()->setSurfaceType(QWindow::MetalSurface);
#else
        windowHandle()->setSurfaceType(QWindow::VulkanSurface);
#endif
    }

    QPaintEngine* paintEngine() const override {
        return nullptr;
    }
};
#endif

#ifdef ENABLE_SOFTWARE_RENDERER
struct SoftwareRenderWidget : public RenderWidget {
    explicit SoftwareRenderWidget(GRenderWindow* parent, Core::System& system_)
        : RenderWidget(parent), system(system_) {}

    void Present() {
        if (!isVisible()) {
            return;
        }
        if (!system.IsPoweredOn()) {
            return;
        }

        using VideoCore::ScreenId;

        const auto layout{Layout::DefaultFrameLayout(width(), height(), false, false)};
        QPainter painter(this);

        const auto draw_screen = [&](ScreenId screen_id) {
            const auto rect =
                screen_id == ScreenId::TopLeft ? layout.top_screen : layout.bottom_screen;
            const QImage screen =
                LoadFramebuffer(screen_id).scaled(rect.GetWidth(), rect.GetHeight());
            painter.drawImage(rect.left, rect.top, screen);
        };

        painter.fillRect(rect(), qRgb(Settings::values.bg_red.GetValue() * 255,
                                      Settings::values.bg_green.GetValue() * 255,
                                      Settings::values.bg_blue.GetValue() * 255));
        draw_screen(ScreenId::TopLeft);
        draw_screen(ScreenId::Bottom);

        if (Settings::values.bezel_enabled.GetValue()) {
            std::vector<QRectF> screens;
            if (layout.top_screen_enabled) {
                screens.emplace_back(layout.top_screen.left, layout.top_screen.top,
                                     layout.top_screen.GetWidth(), layout.top_screen.GetHeight());
            }
            if (layout.bottom_screen_enabled) {
                screens.emplace_back(layout.bottom_screen.left, layout.bottom_screen.top,
                                     layout.bottom_screen.GetWidth(),
                                     layout.bottom_screen.GetHeight());
            }
            StormBezel::PaintBezel(painter, width(), height(), screens,
                                   Settings::values.bezel_style.GetValue(),
                                   StormBezel::DetectActiveSystem(false),
                                   Settings::values.bezel_opacity.GetValue(),
                                   Settings::values.bezel_custom_path.GetValue());
        }

        painter.end();
    }

    void paintEvent(QPaintEvent* event) override {
        Present();
        update();
    }

    QImage LoadFramebuffer(VideoCore::ScreenId screen_id) {
        const auto& renderer = static_cast<SwRenderer::RendererSoftware&>(system.GPU().Renderer());
        const auto& info = renderer.Screen(screen_id);
        const int width = static_cast<int>(info.width);
        const int height = static_cast<int>(info.height);
        QImage image{height, width, QImage::Format_RGBA8888};
        std::memcpy(image.bits(), info.pixels.data(), info.pixels.size());
        return image;
    }

private:
    Core::System& system;
};
#endif

static Frontend::WindowSystemType GetWindowSystemType() {
    // Determine WSI type based on Qt platform.
    const QString platform_name = QGuiApplication::platformName();
    if (platform_name == QStringLiteral("windows"))
        return Frontend::WindowSystemType::Windows;
    else if (platform_name == QStringLiteral("xcb"))
        return Frontend::WindowSystemType::X11;
    else if (platform_name == QStringLiteral("wayland") ||
             platform_name == QStringLiteral("wayland-egl"))
        return Frontend::WindowSystemType::Wayland;
    else if (platform_name == QStringLiteral("cocoa") || platform_name == QStringLiteral("ios"))
        return Frontend::WindowSystemType::MacOS;

    LOG_CRITICAL(Frontend, "Unknown Qt platform!");
    return Frontend::WindowSystemType::Windows;
}

static Frontend::EmuWindow::WindowSystemInfo GetWindowSystemInfo(QWindow* window) {
    Frontend::EmuWindow::WindowSystemInfo wsi;
    wsi.type = GetWindowSystemType();

    if (window) {
#if defined(WIN32)
        // Our Win32 Qt external doesn't have the private API.
        wsi.render_surface = reinterpret_cast<void*>(window->winId());
#elif defined(__APPLE__)
        wsi.render_surface = MetalUtil::CreateMetalLayer(window->winId());
#else
        QPlatformNativeInterface* pni = QGuiApplication::platformNativeInterface();
        wsi.display_connection = pni->nativeResourceForWindow("display", window);
        if (wsi.type == Frontend::WindowSystemType::Wayland)
            wsi.render_surface = pni->nativeResourceForWindow("surface", window);
        else
            wsi.render_surface = reinterpret_cast<void*>(window->winId());
#endif
        wsi.render_surface_scale = static_cast<float>(window->devicePixelRatio());
    } else {
        wsi.render_surface = nullptr;
        wsi.render_surface_scale = 1.0f;
    }

    return wsi;
}

std::unique_ptr<Frontend::GraphicsContext> GRenderWindow::main_context;

GRenderWindow::GRenderWindow(QWidget* parent_, EmuThread* emu_thread_, Core::System& system_,
                             bool is_secondary_)
    : QWidget(parent_), EmuWindow(is_secondary_), emu_thread(emu_thread_), system{system_} {

    setAttribute(Qt::WA_AcceptTouchEvents);
    auto layout = new QHBoxLayout(this);
    layout->setContentsMargins(0, 0, 0, 0);
    setLayout(layout);

    this->setMouseTracking(true);
    strict_context_required = QGuiApplication::platformName() == QStringLiteral("wayland") ||
                              QGuiApplication::platformName() == QStringLiteral("wayland-egl");

    GMainWindow* parent = GetMainWindow();
    connect(this, &GRenderWindow::FirstFrameDisplayed, parent, &GMainWindow::OnLoadComplete);
}

GRenderWindow::~GRenderWindow() {
    if (bezel_watched_window) {
        bezel_watched_window->removeEventFilter(this);
    }
    if (bezel_overlay) {
        bezel_overlay->HideOverlay();
        bezel_overlay.reset();
    }
}

void GRenderWindow::MakeCurrent() {
    main_context->MakeCurrent();
}

void GRenderWindow::DoneCurrent() {
    main_context->DoneCurrent();
}

void GRenderWindow::PollEvents() {
    if (!first_frame) {
        first_frame = true;
        emit FirstFrameDisplayed();
    }
}

// On Qt 5.0+, this correctly gets the size of the framebuffer (pixels).
//
// Older versions get the window size (density independent pixels),
// and hence, do not support DPI scaling ("retina" displays).
// The result will be a viewport that is smaller than the extent of the window.
void GRenderWindow::OnFramebufferSizeChanged() {
    // Screen changes potentially incur a change in screen DPI, hence we should update the
    // framebuffer size with exact rounded physical pixel dimensions
    const qreal pixel_ratio = windowPixelRatio();
    window_info.render_surface_scale = static_cast<float>(pixel_ratio);
    const u32 width = static_cast<u32>(std::max<long>(1L, std::lround(this->width() * pixel_ratio)));
    const u32 height = static_cast<u32>(std::max<long>(1L, std::lround(this->height() * pixel_ratio)));
    UpdateCurrentFramebufferLayout(width, height);
    SyncBezelOverlay();
}

void GRenderWindow::SyncBezelOverlay() {
    // SoftwareRenderWidget and VirtualBoyRenderWidget paint bezels directly in their QPainter paintEvent
    if (GetVirtualBoyWidget() != nullptr) {
        if (bezel_overlay) {
            bezel_overlay->HideOverlay();
        }
        if (child_widget) {
            child_widget->update();
        }
        return;
    }
#ifdef ENABLE_SOFTWARE_RENDERER
    if (dynamic_cast<SoftwareRenderWidget*>(child_widget) != nullptr) {
        if (bezel_overlay) {
            bezel_overlay->HideOverlay();
        }
        if (child_widget) {
            child_widget->update();
        }
        return;
    }
#endif

    if (!Settings::values.bezel_enabled.GetValue() || !child_widget || !isVisible() ||
        emu_thread == nullptr) {
        if (bezel_overlay) {
            bezel_overlay->HideOverlay();
        }
        return;
    }

    QWidget* top_win = window();
    if (top_win && bezel_watched_window != top_win) {
        if (bezel_watched_window) {
            bezel_watched_window->removeEventFilter(this);
        }
        top_win->installEventFilter(this);
        bezel_watched_window = top_win;
    }

    if (!bezel_overlay) {
        bezel_overlay = std::make_unique<StormBezel::BezelOverlayWindow>(top_win ? top_win : this);
    }

    const qreal dpr = std::max<qreal>(1.0, windowPixelRatio());
    const auto layout = GetFramebufferLayout();
    std::vector<QRectF> logical_screens;
    if (layout.top_screen_enabled && layout.top_screen.GetWidth() > 0 &&
        layout.top_screen.GetHeight() > 0) {
        logical_screens.emplace_back(layout.top_screen.left / dpr, layout.top_screen.top / dpr,
                                     layout.top_screen.GetWidth() / dpr,
                                     layout.top_screen.GetHeight() / dpr);
    }
    if (layout.bottom_screen_enabled && layout.bottom_screen.GetWidth() > 0 &&
        layout.bottom_screen.GetHeight() > 0) {
        logical_screens.emplace_back(layout.bottom_screen.left / dpr,
                                     layout.bottom_screen.top / dpr,
                                     layout.bottom_screen.GetWidth() / dpr,
                                     layout.bottom_screen.GetHeight() / dpr);
    }

    bezel_overlay->SyncToTarget(child_widget, logical_screens, false);
}

void GRenderWindow::BackupGeometry() {
    geometry = QWidget::saveGeometry();
}

void GRenderWindow::RestoreGeometry() {
    // We don't want to back up the geometry here (obviously)
    QWidget::restoreGeometry(geometry);
}

void GRenderWindow::restoreGeometry(const QByteArray& geometry) {
    // Make sure users of this class don't need to deal with backing up the geometry themselves
    QWidget::restoreGeometry(geometry);
    BackupGeometry();
}

QByteArray GRenderWindow::saveGeometry() {
    // If we are a top-level widget, store the current geometry
    // otherwise, store the last backup
    if (parent() == nullptr) {
        return QWidget::saveGeometry();
    }

    return geometry;
}

qreal GRenderWindow::windowPixelRatio() const {
    return devicePixelRatioF();
}

std::pair<u32, u32> GRenderWindow::ScaleTouch(const QPointF pos) const {
    const qreal pixel_ratio = windowPixelRatio();
    return {static_cast<u32>(std::max(std::round(pos.x() * pixel_ratio), qreal{0.0})),
            static_cast<u32>(std::max(std::round(pos.y() * pixel_ratio), qreal{0.0}))};
}

void GRenderWindow::closeEvent(QCloseEvent* event) {
    emit Closed();
    QWidget::closeEvent(event);
}

void GRenderWindow::keyPressEvent(QKeyEvent* event) {
    InputCommon::GetKeyboard()->PressKey(event->key());
}

void GRenderWindow::keyReleaseEvent(QKeyEvent* event) {
    InputCommon::GetKeyboard()->ReleaseKey(event->key());
}

void GRenderWindow::mousePressEvent(QMouseEvent* event) {
    if (event->source() == Qt::MouseEventSynthesizedBySystem) {
        return; // touch input is handled in TouchBeginEvent
    }

    const QPointF pos = event->position();
    if (event->button() == Qt::LeftButton) {
        const auto [x, y] = ScaleTouch(pos);
        this->TouchPressed(x, y);
    } else if (event->button() == Qt::RightButton) {
        InputCommon::GetMotionEmu()->BeginTilt(static_cast<int>(std::lround(pos.x())),
                                               static_cast<int>(std::lround(pos.y())));
    } else if (event->button() == Qt::MiddleButton) {
        InputCommon::GetMotionEmu()->BeginLook(static_cast<int>(std::lround(pos.x())),
                                               static_cast<int>(std::lround(pos.y())));
    }
    emit MouseActivity();
}

void GRenderWindow::mouseMoveEvent(QMouseEvent* event) {
    if (event->source() == Qt::MouseEventSynthesizedBySystem) {
        return; // touch input is handled in TouchUpdateEvent
    }

    const QPointF pos = event->position();
    const auto [x, y] = ScaleTouch(pos);
    this->TouchMoved(x, y);
    InputCommon::GetMotionEmu()->Tilt(static_cast<int>(std::lround(pos.x())),
                                      static_cast<int>(std::lround(pos.y())));
    InputCommon::GetMotionEmu()->Look(static_cast<int>(std::lround(pos.x())),
                                      static_cast<int>(std::lround(pos.y())));
    if (Settings::values.render_3d.GetValue() == Settings::StereoRenderOption::GyroParallax &&
        !(event->buttons() & Qt::LeftButton) && this->width() > 0 && this->height() > 0) {
        const float nx = static_cast<float>((pos.x() / static_cast<qreal>(this->width())) * 2.0 - 1.0);
        const float ny = static_cast<float>((pos.y() / static_cast<qreal>(this->height())) * 2.0 - 1.0);
        Settings::values.gyro_3d_tilt_x = std::clamp(nx * 0.65f, -0.65f, 0.65f);
        Settings::values.gyro_3d_tilt_y = std::clamp(ny * 0.65f, -0.65f, 0.65f);
    }
    emit MouseActivity();
}

void GRenderWindow::mouseReleaseEvent(QMouseEvent* event) {
    if (event->source() == Qt::MouseEventSynthesizedBySystem) {
        return; // touch input is handled in TouchEndEvent
    }

    if (event->button() == Qt::LeftButton)
        this->TouchReleased();
    else if (event->button() == Qt::RightButton)
        InputCommon::GetMotionEmu()->EndTilt();
    else if (event->button() == Qt::MiddleButton)
        InputCommon::GetMotionEmu()->EndLook();
    emit MouseActivity();
}

void GRenderWindow::TouchBeginEvent(const QTouchEvent* event) {
    // TouchBegin always has exactly one touch point, so take the .first()
    const auto [x, y] = ScaleTouch(event->points().first().position());
    this->TouchPressed(x, y);
}

void GRenderWindow::TouchUpdateEvent(const QTouchEvent* event) {
    QPointF pos;
    int active_points = 0;

    // average all active touch points
    for (const auto& tp : event->points()) {
        if (tp.state() & (Qt::TouchPointPressed | Qt::TouchPointMoved | Qt::TouchPointStationary)) {
            active_points++;
            pos += tp.position();
        }
    }

    if (active_points == 0) {
        return;
    }

    pos /= active_points;

    const auto [x, y] = ScaleTouch(pos);
    this->TouchMoved(x, y);
}

void GRenderWindow::TouchEndEvent() {
    this->TouchReleased();
}

bool GRenderWindow::event(QEvent* event) {
    switch (event->type()) {
    case QEvent::TouchBegin:
        TouchBeginEvent(static_cast<QTouchEvent*>(event));
        return true;
    case QEvent::TouchUpdate:
        TouchUpdateEvent(static_cast<QTouchEvent*>(event));
        return true;
    case QEvent::TouchEnd:
    case QEvent::TouchCancel:
        TouchEndEvent();
        return true;
    case QEvent::DevicePixelRatioChange:
    case QEvent::ScreenChangeInternal:
        OnFramebufferSizeChanged();
        break;
    default:
        break;
    }

    return QWidget::event(event);
}

void GRenderWindow::focusOutEvent(QFocusEvent* event) {
    QWidget::focusOutEvent(event);
    if (auto* keyboard = InputCommon::GetKeyboard(); keyboard) {
        keyboard->ReleaseAllKeys();
    }
    has_focus = false;
}

void GRenderWindow::focusInEvent(QFocusEvent* event) {
    QWidget::focusInEvent(event);
    has_focus = true;
}

void GRenderWindow::resizeEvent(QResizeEvent* event) {
    QWidget::resizeEvent(event);
    OnFramebufferSizeChanged();
}

bool GRenderWindow::InitRenderTarget() {
    {
        // Create a dummy render widget so that Qt
        // places the render window at the correct position.
        const RenderWidget dummy_widget{this};
    }

    first_frame = false;

    const auto graphics_api = Settings::GetWorkingGraphicsAPI();
    switch (graphics_api) {
#ifdef ENABLE_SOFTWARE_RENDERER
    case Settings::GraphicsAPI::Software:
        InitializeSoftware();
        break;
#endif
#ifdef ENABLE_OPENGL
    case Settings::GraphicsAPI::OpenGL:
        if (!InitializeOpenGL() || !LoadOpenGL()) {
            return false;
        }
        break;
#endif
#ifdef ENABLE_VULKAN
    case Settings::GraphicsAPI::Vulkan:
        InitializeVulkan();
        break;
#endif
    default:
        LOG_CRITICAL(Frontend,
                     "Unknown or unsupported graphics API {}, falling back to available default",
                     graphics_api);
#ifdef ENABLE_OPENGL
        if (!InitializeOpenGL() || !LoadOpenGL()) {
            return false;
        }
#elif ENABLE_VULKAN
        InitializeVulkan();
#elif ENABLE_SOFTWARE_RENDERER
        InitializeSoftware();
#else
// TODO: Add a null renderer backend for this, perhaps.
#error "At least one renderer must be enabled."
#endif
        break;
    }

    // Update the Window System information with the new render target
    window_info = GetWindowSystemInfo(child_widget->windowHandle());

    child_widget->resize(Core::kScreenTopWidth, Core::kScreenTopHeight + Core::kScreenBottomHeight);

    layout()->addWidget(child_widget);
    // Reset minimum required size to avoid resizing issues on the main window after restarting.
    setMinimumSize(1, 1);

    resize(Core::kScreenTopWidth, Core::kScreenTopHeight + Core::kScreenBottomHeight);
    OnMinimalClientAreaChangeRequest(GetActiveConfig().min_client_area_size);
    OnFramebufferSizeChanged();
    BackupGeometry();

    return true;
}

void GRenderWindow::InitVirtualBoyRenderTarget() {
    ReleaseRenderTarget();

    auto* vb_widget = new VirtualBoyRenderWidget(this);
    child_widget = vb_widget;

    layout()->addWidget(child_widget);
    setMinimumSize(1, 1);

    const int init_width = StormVB::kVbScreenWidth * 2;
    const int init_height = StormVB::kVbScreenHeight * 2;
    child_widget->resize(init_width, init_height);
    resize(init_width, init_height);
    BackupGeometry();
    first_frame = false;
}

VirtualBoyRenderWidget* GRenderWindow::GetVirtualBoyWidget() const {
    return qobject_cast<VirtualBoyRenderWidget*>(child_widget);
}

void GRenderWindow::ReleaseRenderTarget() {
    if (bezel_overlay) {
        bezel_overlay->HideOverlay();
    }
    if (child_widget) {
        layout()->removeWidget(child_widget);
        child_widget->deleteLater();
        child_widget = nullptr;
    }
    main_context.reset();
}

void GRenderWindow::CaptureScreenshot(u32 res_scale, const QString& screenshot_path,
                                      std::function<void()> on_finished) {
    if (auto* vb_widget = GetVirtualBoyWidget()) {
        const QImage snapshot = vb_widget->SnapshotFrame();
        const std::string std_screenshot_path = screenshot_path.toStdString();
        if (!snapshot.isNull() && snapshot.save(screenshot_path)) {
            LOG_INFO(Frontend, "Screenshot saved to \"{}\"", std_screenshot_path);
        } else {
            LOG_ERROR(Frontend, "Failed to save screenshot to \"{}\"", std_screenshot_path);
        }
        if (on_finished) {
            QMetaObject::invokeMethod(
                this, [cb = std::move(on_finished)]() { cb(); }, Qt::QueuedConnection);
        }
        return;
    }

    auto& renderer = system.GPU().Renderer();
    if (res_scale == 0) {
        res_scale = renderer.GetResolutionScaleFactor();
    }

    const auto layout{Layout::FrameLayoutFromResolutionScale(res_scale, is_secondary)};
    auto captured_image =
        std::make_shared<QImage>(QSize(layout.width, layout.height), QImage::Format_RGB32);
    renderer.RequestScreenshot(
        captured_image->bits(),
        [this, captured_image, screenshot_path, on_finished = std::move(on_finished)](
            bool invert_y) mutable {
            const std::string std_screenshot_path = screenshot_path.toStdString();
            if (GetMirroredImage(*captured_image, false, invert_y).save(screenshot_path)) {
                LOG_INFO(Frontend, "Screenshot saved to \"{}\"", std_screenshot_path);
            } else {
                LOG_ERROR(Frontend, "Failed to save screenshot to \"{}\"", std_screenshot_path);
            }
            if (on_finished) {
                QMetaObject::invokeMethod(
                    this, [cb = std::move(on_finished)]() { cb(); }, Qt::QueuedConnection);
            }
        },
        layout);
}

void GRenderWindow::OnMinimalClientAreaChangeRequest(std::pair<u32, u32> minimal_size) {
    setMinimumSize(minimal_size.first, minimal_size.second);
}

#ifdef ENABLE_OPENGL
bool GRenderWindow::InitializeOpenGL() {
    if (!QOpenGLContext::supportsThreadedOpenGL()) {
        QMessageBox::warning(this, tr("OpenGL not available!"),
                             tr("OpenGL shared contexts are not supported."));
        return false;
    }

    // TODO: One of these flags might be interesting: WA_OpaquePaintEvent, WA_NoBackground,
    // WA_DontShowOnScreen, WA_DeleteOnClose
    auto child = new OpenGLRenderWidget(this, system, is_secondary);
    child_widget = child;
    child_widget->windowHandle()->create();

    if (!main_context) {
        main_context = std::make_unique<OpenGLSharedContext>();
    }

    auto child_context = CreateSharedContext();
    child->SetContext(std::move(child_context));

    auto format = child_widget->windowHandle()->format();
    format.setSwapInterval(Settings::values.use_vsync.GetValue());
    child_widget->windowHandle()->setFormat(format);

    return true;
}

static void* GetProcAddressGL(const char* name) {
    return reinterpret_cast<void*>(QOpenGLContext::currentContext()->getProcAddress(name));
}

bool GRenderWindow::LoadOpenGL() {
    auto context = CreateSharedContext();
    auto scope = context->Acquire();
    const auto gles = context->IsGLES();

    auto gl_load_func = gles ? gladLoadGLES2Loader : gladLoadGLLoader;
    if (!gl_load_func(GetProcAddressGL)) {
        QMessageBox::warning(
            this, tr("Error while initializing OpenGL!"),
            tr("Your GPU may not support OpenGL, or you do not have the latest graphics driver."));
        return false;
    }

    const QString renderer =
        QString::fromUtf8(reinterpret_cast<const char*>(glGetString(GL_RENDERER)));

    if (!gles && !GLAD_GL_VERSION_4_3) {
        LOG_ERROR(Frontend, "GPU does not support OpenGL 4.3: {}", renderer.toStdString());
        QMessageBox::warning(this, tr("Error while initializing OpenGL 4.3!"),
                             tr("Your GPU may not support OpenGL 4.3, or you do not have the "
                                "latest graphics driver.<br><br>GL Renderer:<br>%1")
                                 .arg(renderer));
        return false;
    } else if (gles && !GLAD_GL_ES_VERSION_3_2) {
        LOG_ERROR(Frontend, "GPU does not support OpenGL ES 3.2: {}", renderer.toStdString());
        QMessageBox::warning(this, tr("Error while initializing OpenGL ES 3.2!"),
                             tr("Your GPU may not support OpenGL ES 3.2, or you do not have the "
                                "latest graphics driver.<br><br>GL Renderer:<br>%1")
                                 .arg(renderer));
        return false;
    }

    return true;
}
#endif

#ifdef ENABLE_VULKAN
void GRenderWindow::InitializeVulkan() {
    auto child = new VulkanRenderWidget(this);
    child_widget = child;
    child_widget->windowHandle()->create();
    main_context = std::make_unique<DummyContext>();
}
#endif

#ifdef ENABLE_SOFTWARE_RENDERER
void GRenderWindow::InitializeSoftware() {
    child_widget = new SoftwareRenderWidget(this, system);
    main_context = std::make_unique<DummyContext>();
}
#endif

void GRenderWindow::OnEmulationStarting(EmuThread* emu_thread) {
    this->emu_thread = emu_thread;
#ifdef ENABLE_OPENGL
    if (auto* gl_widget = dynamic_cast<OpenGLRenderWidget*>(child_widget)) {
        gl_widget->StartPresenting();
    }
#endif
    SyncBezelOverlay();
}

void GRenderWindow::OnEmulationStopping() {
    if (bezel_overlay) {
        bezel_overlay->HideOverlay();
    }
#ifdef ENABLE_OPENGL
    // The renderer is destroyed when the emulation thread ends, so presenting must stop first
    if (auto* gl_widget = dynamic_cast<OpenGLRenderWidget*>(child_widget)) {
        gl_widget->StopPresenting();
    }
#endif
    emu_thread = nullptr;
}

void GRenderWindow::showEvent(QShowEvent* event) {
    QWidget::showEvent(event);
    if (QWindow* wh = windowHandle() ? windowHandle() : (window() ? window()->windowHandle() : nullptr)) {
        connect(wh, &QWindow::screenChanged, this, [this] { OnFramebufferSizeChanged(); },
                Qt::UniqueConnection);
    }
    OnFramebufferSizeChanged();
}

void GRenderWindow::hideEvent(QHideEvent* event) {
    QWidget::hideEvent(event);
    if (bezel_overlay) {
        bezel_overlay->HideOverlay();
    }
}

void GRenderWindow::moveEvent(QMoveEvent* event) {
    QWidget::moveEvent(event);
    SyncBezelOverlay();
}

bool GRenderWindow::eventFilter(QObject* watched, QEvent* event) {
    if (watched == bezel_watched_window && event != nullptr) {
        switch (event->type()) {
        case QEvent::Move:
        case QEvent::Resize:
        case QEvent::Show:
        case QEvent::WindowStateChange:
        case QEvent::ActivationChange:
            SyncBezelOverlay();
            break;
        case QEvent::Hide:
            if (bezel_overlay) {
                bezel_overlay->HideOverlay();
            }
            break;
        default:
            break;
        }
    }
    return QWidget::eventFilter(watched, event);
}

std::unique_ptr<Frontend::GraphicsContext> GRenderWindow::CreateSharedContext() const {
#ifdef ENABLE_OPENGL
    const auto graphics_api = Settings::GetWorkingGraphicsAPI();
    if (graphics_api == Settings::GraphicsAPI::OpenGL) {
        auto gl_context = static_cast<OpenGLSharedContext*>(main_context.get());
        // Bind the shared contexts to the main surface in case the backend wants to take over
        // presentation
        return std::make_unique<OpenGLSharedContext>(gl_context->GetShareContext(),
                                                     child_widget->windowHandle());
    }
#endif
    return std::make_unique<DummyContext>();
}

namespace {
#pragma pack(push, 1)
struct VbCstHeader {
    std::array<u8, 4> filetype{};
    u64_le program_id{};
    std::array<u8, 20> revision{};
    u64_le time{};
    std::array<u8, 20> build_name{};
    u32_le zero{};
    std::array<u8, 20> build_version{};
    u32_le zero_2{};
    std::array<u8, 168> reserved{};
};
#pragma pack(pop)
static_assert(sizeof(VbCstHeader) == 256, "VbCstHeader must be 256 bytes");
} // namespace

VirtualBoyRenderWidget::VirtualBoyRenderWidget(QWidget* parent) : QWidget(parent) {
    setAttribute(Qt::WA_OpaquePaintEvent, true);
}

void VirtualBoyRenderWidget::UpdateFrame(const QImage& frame) {
    {
        std::scoped_lock lock{frame_mutex};
        current_frame = frame;
    }
    update();
}

QImage VirtualBoyRenderWidget::SnapshotFrame() const {
    std::scoped_lock lock{frame_mutex};
    return current_frame.copy();
}

void VirtualBoyRenderWidget::paintEvent(QPaintEvent*) {
    QPainter painter(this);
    const int bg_r =
        std::clamp<int>(static_cast<int>(std::lround(Settings::values.bg_red.GetValue() * 255.0f)), 0, 255);
    const int bg_g =
        std::clamp<int>(static_cast<int>(std::lround(Settings::values.bg_green.GetValue() * 255.0f)), 0, 255);
    const int bg_b =
        std::clamp<int>(static_cast<int>(std::lround(Settings::values.bg_blue.GetValue() * 255.0f)), 0, 255);
    painter.fillRect(rect(), QColor(bg_r, bg_g, bg_b));

    QImage frame_copy;
    {
        std::scoped_lock lock{frame_mutex};
        frame_copy = current_frame;
    }
    if (frame_copy.isNull() || frame_copy.width() <= 0 || frame_copy.height() <= 0) {
        return;
    }

    const qreal target_w = static_cast<qreal>(width());
    const qreal target_h = static_cast<qreal>(height());
    const qreal src_aspect =
        static_cast<qreal>(frame_copy.width()) / static_cast<qreal>(frame_copy.height());
    qreal draw_w = target_w;
    qreal draw_h = draw_w / src_aspect;
    if (draw_h > target_h) {
        draw_h = target_h;
        draw_w = draw_h * src_aspect;
    }
    const qreal draw_x = (target_w - draw_w) * 0.5;
    const qreal draw_y = (target_h - draw_h) * 0.5;

    painter.setRenderHint(QPainter::SmoothPixmapTransform,
                          Settings::values.filter_mode.GetValue());
    const QRectF vb_rect(draw_x, draw_y, draw_w, draw_h);
    painter.drawImage(vb_rect, frame_copy);

    if (Settings::values.bezel_enabled.GetValue()) {
        StormBezel::PaintBezel(painter, width(), height(), {vb_rect},
                               Settings::values.bezel_style.GetValue(),
                               StormBezel::DetectActiveSystem(true),
                               Settings::values.bezel_opacity.GetValue(),
                               Settings::values.bezel_custom_path.GetValue());
    }
}

VirtualBoyEmuThread::VirtualBoyEmuThread(QWidget*)
    : QThread(), core(std::make_unique<StormVB::VirtualBoyCore>()) {}

VirtualBoyEmuThread::~VirtualBoyEmuThread() {
    RequestStop();
    if (isRunning()) {
        wait();
    }
    audio_sink.reset();
    if (core && core->IsLoaded()) {
        core->SaveSram(GetSramPath());
        core->Shutdown();
    }
}

bool VirtualBoyEmuThread::LoadRom(const QString& path) {
    rom_path = path;
    u32 sample_rate = 32728;
    const auto sink_type = Settings::values.output_type.GetValue();
    const auto sink_device = Settings::values.output_device.GetValue();
    audio_sink = AudioCore::GetSinkDetails(sink_type).create_sink(sink_device);
    if (audio_sink) {
        sample_rate = audio_sink->GetNativeSampleRate();
        if (sample_rate == 0) {
            sample_rate = 32728;
        }
        audio_sink->SetCallback([this](s16* out, std::size_t num_frames) {
            const float vol = running.load() ? Settings::Volume() : 0.0f;
            const std::size_t popped_frames = audio_ring.Pop(out, num_frames);
            const std::size_t popped_samples = popped_frames * 2;
            const std::size_t total_samples = num_frames * 2;
            if (vol != 1.0f) {
                for (std::size_t i = 0; i < popped_samples; ++i) {
                    const float scaled =
                        std::clamp(static_cast<float>(out[i]) * vol, -32768.0f, 32767.0f);
                    out[i] = static_cast<s16>(scaled);
                }
            }
            if (popped_samples < total_samples) {
                std::memset(out + popped_samples, 0,
                            (total_samples - popped_samples) * sizeof(s16));
            }
        });
    }

    if (!core->LoadRom(path.toStdString(), sample_rate)) {
        audio_sink.reset();
        return false;
    }

    const auto& info = core->GetRomInfo();
    title_id = 0x5642000000000000ULL | static_cast<u64>(info.crc32);
    const QString header_title = QString::fromStdString(info.title).trimmed();
    title_name = header_title.isEmpty() ? QFileInfo(path).completeBaseName() : header_title;

    const std::string sram_path = GetSramPath();
    FileUtil::CreateFullPath(sram_path);
    core->LoadSram(sram_path);
    first_frame_emitted = false;
    return true;
}

std::string VirtualBoyEmuThread::GetSramPath() const {
    return FileUtil::GetUserPath(FileUtil::UserPath::SDMCDir) +
           fmt::format("storm_vb/{:08X}.srm", core->GetRomInfo().crc32);
}

bool VirtualBoyEmuThread::WriteSaveStateSlot(u32 slot) {
    if (!core || !core->IsLoaded()) {
        return false;
    }
    const auto state_bytes = core->SaveState();
    if (state_bytes.empty()) {
        return false;
    }
    const std::string dir = FileUtil::GetUserPath(FileUtil::UserPath::StatesDir);
    FileUtil::CreateFullPath(dir);
    const std::string path = fmt::format("{}{:016X}.{:02d}.cst", dir, title_id, slot);
    FileUtil::IOFile file(path, "wb");
    if (!file) {
        return false;
    }

    VbCstHeader header{};
    header.filetype = {'C', 'S', 'T', 0x1B};
    header.program_id = title_id;
    header.time = static_cast<u64>(
        std::chrono::duration_cast<std::chrono::seconds>(
            std::chrono::system_clock::now().time_since_epoch())
            .count());

    const std::size_t h_written = file.WriteBytes(&header, sizeof(header));
    const std::size_t b_written = file.WriteBytes(state_bytes.data(), state_bytes.size());
    return h_written == sizeof(header) && b_written == state_bytes.size();
}

bool VirtualBoyEmuThread::ReadSaveStateSlot(u32 slot) {
    if (!core || !core->IsLoaded()) {
        return false;
    }
    const std::string path = fmt::format("{}{:016X}.{:02d}.cst",
                                         FileUtil::GetUserPath(FileUtil::UserPath::StatesDir),
                                         title_id, slot);
    FileUtil::IOFile file(path, "rb");
    if (!file) {
        return false;
    }
    const u64 file_size = file.GetSize();
    if (file_size <= sizeof(VbCstHeader)) {
        return false;
    }
    VbCstHeader header{};
    if (file.ReadBytes(&header, sizeof(header)) != sizeof(header)) {
        return false;
    }
    const std::array<u8, 4> expected_magic{'C', 'S', 'T', 0x1B};
    if (header.filetype != expected_magic || header.program_id != title_id) {
        return false;
    }
    const std::size_t payload_size = static_cast<std::size_t>(file_size - sizeof(VbCstHeader));
    std::vector<u8> payload(payload_size);
    if (file.ReadBytes(payload.data(), payload_size) != payload_size) {
        return false;
    }
    return core->LoadState(payload.data(), payload.size());
}

void VirtualBoyEmuThread::QueueSaveState(u32 slot) {
    pending_save_slot.store(static_cast<int>(slot));
}

void VirtualBoyEmuThread::QueueLoadState(u32 slot) {
    pending_load_slot.store(static_cast<int>(slot));
}

void VirtualBoyEmuThread::SetRunning(bool is_running) {
    {
        std::scoped_lock lock{running_mutex};
        running.store(is_running);
    }
    running_cv.notify_all();
}

void VirtualBoyEmuThread::ExecStep() {
    {
        std::scoped_lock lock{running_mutex};
        exec_step.store(true);
    }
    running_cv.notify_all();
}

void VirtualBoyEmuThread::RequestStop() {
    {
        std::scoped_lock lock{running_mutex};
        stop_run.store(true);
        running.store(false);
    }
    running_cv.notify_all();
}

void VirtualBoyEmuThread::GetPerfStats(double& fps, double& speed, double& frametime_ms) const {
    std::scoped_lock lock{perf_mutex};
    fps = perf_fps;
    speed = perf_speed;
    frametime_ms = perf_frametime_ms;
}

void VirtualBoyEmuThread::run() {
    Common::SetCurrentThreadName("STORM_VB_Core");

    std::array<std::unique_ptr<Input::ButtonDevice>, Settings::NativeButton::NumButtons> buttons;
    for (int i = 0; i < Settings::NativeButton::NumButtons; ++i) {
        buttons[static_cast<std::size_t>(i)] = Input::CreateDevice<Input::ButtonDevice>(
            Settings::values.current_input_profile.buttons[static_cast<std::size_t>(i)]);
    }
    auto circle_pad = Input::CreateDevice<Input::AnalogDevice>(
        Settings::values.current_input_profile.analogs[Settings::NativeAnalog::CirclePad]);
    auto c_stick = Input::CreateDevice<Input::AnalogDevice>(
        Settings::values.current_input_profile.analogs[Settings::NativeAnalog::CStick]);

    auto kb_r_up = Input::CreateDevice<Input::ButtonDevice>(InputCommon::GenerateKeyboardParam(Qt::Key_I));
    auto kb_r_down = Input::CreateDevice<Input::ButtonDevice>(InputCommon::GenerateKeyboardParam(Qt::Key_K));
    auto kb_r_left = Input::CreateDevice<Input::ButtonDevice>(InputCommon::GenerateKeyboardParam(Qt::Key_J));
    auto kb_r_right = Input::CreateDevice<Input::ButtonDevice>(InputCommon::GenerateKeyboardParam(Qt::Key_L));

    std::vector<u8> left_lum(static_cast<std::size_t>(StormVB::kVbScreenWidth) *
                                 StormVB::kVbScreenHeight,
                             0);
    std::vector<u8> right_lum(static_cast<std::size_t>(StormVB::kVbScreenWidth) *
                                  StormVB::kVbScreenHeight,
                              0);
    std::vector<s16> pcm_samples;
    StormVB::StereoFrameRgba rgba_frame;
    std::array<QImage, 2> staging_frames;
    int staging_idx = 0;

    auto next_frame_time = std::chrono::steady_clock::now();
    auto last_perf_tp = std::chrono::steady_clock::now();
    u32 perf_frames = 0;
    u32 sram_autosave_counter = 0;

    while (!stop_run.load()) {
        if (!running.load() && !exec_step.load()) {
            std::unique_lock lock{running_mutex};
            running_cv.wait(lock, [this] {
                return running.load() || exec_step.load() || stop_run.load();
            });
            next_frame_time = std::chrono::steady_clock::now();
            last_perf_tp = std::chrono::steady_clock::now();
            perf_frames = 0;
            continue;
        }

        const int save_slot = pending_save_slot.exchange(-1);
        if (save_slot >= 0) {
            const bool ok = WriteSaveStateSlot(static_cast<u32>(save_slot));
            emit SaveStateCompleted(ok, static_cast<u32>(save_slot), true);
        }
        const int load_slot = pending_load_slot.exchange(-1);
        if (load_slot >= 0) {
            const bool ok = ReadSaveStateSlot(static_cast<u32>(load_slot));
            emit SaveStateCompleted(ok, static_cast<u32>(load_slot), false);
        }

        u16 vb_buttons = 0;
        const auto btn_pressed = [&buttons](Settings::NativeButton::Values b) -> bool {
            const auto& dev = buttons[static_cast<std::size_t>(b)];
            return dev && dev->GetStatus();
        };
        if (btn_pressed(Settings::NativeButton::A)) {
            vb_buttons |= StormVB::VB_BTN_A;
        }
        if (btn_pressed(Settings::NativeButton::B)) {
            vb_buttons |= StormVB::VB_BTN_B;
        }
        if (btn_pressed(Settings::NativeButton::L) || btn_pressed(Settings::NativeButton::ZL)) {
            vb_buttons |= StormVB::VB_BTN_L;
        }
        if (btn_pressed(Settings::NativeButton::R) || btn_pressed(Settings::NativeButton::ZR)) {
            vb_buttons |= StormVB::VB_BTN_R;
        }
        if (btn_pressed(Settings::NativeButton::Start)) {
            vb_buttons |= StormVB::VB_BTN_START;
        }
        if (btn_pressed(Settings::NativeButton::Select)) {
            vb_buttons |= StormVB::VB_BTN_SELECT;
        }

        const auto [cp_x, cp_y] = circle_pad ? circle_pad->GetStatus() : std::make_pair(0.0f, 0.0f);
        if (btn_pressed(Settings::NativeButton::Up) || cp_y > 0.35f) {
            vb_buttons |= StormVB::VB_BTN_L_UP;
        }
        if (btn_pressed(Settings::NativeButton::Down) || cp_y < -0.35f) {
            vb_buttons |= StormVB::VB_BTN_L_DOWN;
        }
        if (btn_pressed(Settings::NativeButton::Left) || cp_x < -0.35f) {
            vb_buttons |= StormVB::VB_BTN_L_LEFT;
        }
        if (btn_pressed(Settings::NativeButton::Right) || cp_x > 0.35f) {
            vb_buttons |= StormVB::VB_BTN_L_RIGHT;
        }

        const auto [cs_x, cs_y] = c_stick ? c_stick->GetStatus() : std::make_pair(0.0f, 0.0f);
        if (btn_pressed(Settings::NativeButton::X) || cs_y > 0.35f ||
            (kb_r_up && kb_r_up->GetStatus())) {
            vb_buttons |= StormVB::VB_BTN_R_UP;
        }
        if (cs_y < -0.35f || (kb_r_down && kb_r_down->GetStatus())) {
            vb_buttons |= StormVB::VB_BTN_R_DOWN;
        }
        if (btn_pressed(Settings::NativeButton::Y) || cs_x < -0.35f ||
            (kb_r_left && kb_r_left->GetStatus())) {
            vb_buttons |= StormVB::VB_BTN_R_LEFT;
        }
        if (cs_x > 0.35f || (kb_r_right && kb_r_right->GetStatus())) {
            vb_buttons |= StormVB::VB_BTN_R_RIGHT;
        }

        core->RunFrame(vb_buttons, left_lum, right_lum, pcm_samples, false);

        if (!pcm_samples.empty() && audio_sink) {
            const std::size_t stereo_frames = pcm_samples.size() / 2;
            audio_ring.Push(pcm_samples.data(), stereo_frames);
        }

        StormVB::StereoRenderParams params{};
        params.mode = static_cast<Settings::StereoRenderOption>(
            std::clamp<int>(static_cast<int>(Settings::values.render_3d.GetValue()), 0, 7));
        params.factor_3d = Settings::values.factor_3d.GetValue();
        params.swap_eyes = Settings::values.swap_eyes_3d.GetValue();
        params.palette_index = Settings::values.vb_color_palette.GetValue();
        params.anaglyph_preset = Settings::values.vb_anaglyph_preset.GetValue();
        params.cardboard_screen_size = Settings::values.cardboard_screen_size.GetValue();
        params.cardboard_x_shift = Settings::values.cardboard_x_shift.GetValue();
        params.cardboard_y_shift = Settings::values.cardboard_y_shift.GetValue();
        params.gyro_tilt_x = Settings::values.gyro_3d_tilt_x;
        params.gyro_tilt_y = Settings::values.gyro_3d_tilt_y;
        params.gyro_strength = Settings::values.gyro_3d_strength.GetValue();

        const bool mono_right_eye =
            params.mode == Settings::StereoRenderOption::Off &&
            Settings::values.mono_render_option.GetValue() == Settings::MonoRenderOption::RightEye;
        const std::vector<u8>& primary_lum = mono_right_eye ? right_lum : left_lum;
        StormVB::StereoPresenter::Render(primary_lum, right_lum, params, rgba_frame);
        if (rgba_frame.width > 0 && rgba_frame.height > 0 && !rgba_frame.pixels.empty()) {
            staging_idx ^= 1;
            QImage& target = staging_frames[static_cast<std::size_t>(staging_idx)];
            if (target.isNull() || target.width() != rgba_frame.width ||
                target.height() != rgba_frame.height || target.format() != QImage::Format_RGBA8888) {
                target = QImage(rgba_frame.width, rgba_frame.height, QImage::Format_RGBA8888);
            }
            const int row_bytes = rgba_frame.width * 4;
            if (target.bytesPerLine() == row_bytes) {
                std::memcpy(target.bits(), rgba_frame.pixels.data(),
                            static_cast<std::size_t>(row_bytes) *
                                static_cast<std::size_t>(rgba_frame.height));
            } else {
                uchar* dst = target.bits();
                for (int y = 0; y < rgba_frame.height; ++y) {
                    std::memcpy(dst + y * target.bytesPerLine(),
                                rgba_frame.pixels.data() + y * row_bytes,
                                static_cast<std::size_t>(row_bytes));
                }
            }
            emit FrameReady(target);
            if (!first_frame_emitted) {
                first_frame_emitted = true;
                emit FirstFrameDisplayed();
            }
        }

        if (++sram_autosave_counter >= 180) {
            sram_autosave_counter = 0;
            core->SaveSram(GetSramPath());
        }

        if (exec_step.exchange(false)) {
            running.store(false);
        }

        const double frame_limit = Settings::GetFrameLimit();
        if (frame_limit > 0.0) {
            const double target_us = 1000000.0 / (StormVB::kVbFps * (frame_limit / 100.0));
            const auto target_duration =
                std::chrono::microseconds(static_cast<s64>(std::llround(target_us)));
            next_frame_time += target_duration;
            const auto now_tp = std::chrono::steady_clock::now();
            if (now_tp < next_frame_time) {
                const auto wait_dur = next_frame_time - now_tp;
#ifdef _WIN32
                struct VbHighResTimerHolder {
                    HANDLE handle = nullptr;
                    VbHighResTimerHolder() {
                        handle = CreateWaitableTimerExW(nullptr, nullptr,
                                                        CREATE_WAITABLE_TIMER_HIGH_RESOLUTION,
                                                        TIMER_ALL_ACCESS);
                    }
                    ~VbHighResTimerHolder() {
                        if (handle) {
                            CloseHandle(handle);
                        }
                    }
                };
                thread_local VbHighResTimerHolder vb_timer;
                const auto ns =
                    std::chrono::duration_cast<std::chrono::nanoseconds>(wait_dur).count();
                if (vb_timer.handle && ns >= 100) {
                    LARGE_INTEGER due_time;
                    due_time.QuadPart = -(ns / 100);
                    if (SetWaitableTimer(vb_timer.handle, &due_time, 0, nullptr, nullptr, FALSE)) {
                        WaitForSingleObject(vb_timer.handle, INFINITE);
                    } else {
                        std::this_thread::sleep_until(next_frame_time);
                    }
                } else {
                    std::this_thread::sleep_until(next_frame_time);
                }
#else
                std::this_thread::sleep_until(next_frame_time);
#endif
            } else if ((now_tp - next_frame_time) > (target_duration * 3)) {
                next_frame_time = now_tp;
            }
        }

        ++perf_frames;
        const auto now = std::chrono::steady_clock::now();
        const double window_ms =
            std::chrono::duration<double, std::milli>(now - last_perf_tp).count();
        if (window_ms >= 500.0) {
            const double fps_val = (static_cast<double>(perf_frames) * 1000.0) / window_ms;
            const double speed_val = (fps_val / StormVB::kVbFps) * 100.0;
            const double ft_val = window_ms / static_cast<double>(perf_frames);
            {
                std::scoped_lock lock{perf_mutex};
                perf_fps = fps_val;
                perf_speed = speed_val;
                perf_frametime_ms = ft_val;
            }
            perf_frames = 0;
            last_perf_tp = now;
        }
    }

    core->SaveSram(GetSramPath());
}
