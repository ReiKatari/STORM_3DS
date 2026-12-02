// Copyright 2014-2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv2 or any later version
// Refer to the misc/licenses/gplv2.txt file included.

#pragma once

#include <atomic>
#include <condition_variable>
#include <functional>
#include <memory>
#include <mutex>
#include <vector>
#include <QColor>
#include <QImage>
#include <QPointer>
#include <QThread>
#include <QWidget>
#include "common/ring_buffer.h"
#include "core/core.h"
#include "core/frontend/emu_window.h"

class QKeyEvent;
class QPaintEvent;
class QTouchEvent;

class GRenderWindow;

namespace AudioCore {
class Sink;
}

namespace Core {
class System;
}

namespace StormVB {
class VirtualBoyCore;
}

namespace StormBezel {
class BezelOverlayWindow;
}

namespace VideoCore {
enum class LoadCallbackStage;
}

class EmuThread final : public QThread {
    Q_OBJECT

public:
    explicit EmuThread(Core::System& system_, Frontend::GraphicsContext& context);
    ~EmuThread() override;

    /**
     * Start emulation (on new thread)
     * @warning Only call when not running!
     */
    void run() override;

    /**
     * Steps the emulation thread by a single CPU instruction (if the CPU is not already running)
     * @note This function is thread-safe
     */
    void ExecStep() {
        exec_step = true;
        running_cv.notify_all();
    }

    /**
     * Sets whether the emulation thread is running or not
     * @param running Boolean value, set the emulation thread to running if true
     * @note This function is thread-safe
     */
    void SetRunning(bool running) {
        std::unique_lock lock{running_mutex};
        this->running = running;
        lock.unlock();
        running_cv.notify_all();
    }

    /**
     * Check if the emulation thread is running or not
     * @return True if the emulation thread is running, otherwise false
     * @note This function is thread-safe
     */
    bool IsRunning() const {
        return running;
    }

    /**
     * Requests for the emulation thread to stop running
     */
    void RequestStop() {
        stop_run = true;
        SetRunning(false);
    };

private:
    bool exec_step = false;
    bool running = false;
    std::atomic<bool> stop_run{false};
    std::mutex running_mutex;
    std::condition_variable running_cv;

    Core::System& system;
    Frontend::GraphicsContext& core_context;

signals:
    /**
     * Emitted when the CPU has halted execution
     *
     * @warning When connecting to this signal from other threads, make sure to specify either
     * Qt::QueuedConnection (invoke slot within the destination object's message thread) or even
     * Qt::BlockingQueuedConnection (additionally block source thread until slot returns)
     */
    void DebugModeEntered();

    /**
     * Emitted right before the CPU continues execution
     *
     * @warning When connecting to this signal from other threads, make sure to specify either
     * Qt::QueuedConnection (invoke slot within the destination object's message thread) or even
     * Qt::BlockingQueuedConnection (additionally block source thread until slot returns)
     */
    void DebugModeLeft();

    void ErrorThrown(Core::System::ResultStatus, std::string);

    void LoadProgress(VideoCore::LoadCallbackStage stage, std::size_t value, std::size_t total,
                      const std::string& object);

    void SwitchDiskResources(VideoCore::LoadCallbackStage stage, std::size_t value,
                             std::size_t total, const std::string& object);

    void HideLoadingScreen();
};

class VirtualBoyRenderWidget final : public QWidget {
    Q_OBJECT

public:
    explicit VirtualBoyRenderWidget(QWidget* parent = nullptr);
    ~VirtualBoyRenderWidget() override = default;

    void UpdateFrame(const QImage& frame);
    QImage SnapshotFrame() const;

protected:
    void paintEvent(QPaintEvent* event) override;

private:
    mutable std::mutex frame_mutex;
    QImage current_frame;
};

class VirtualBoyEmuThread final : public QThread {
    Q_OBJECT

public:
    explicit VirtualBoyEmuThread(QWidget* render_parent = nullptr);
    ~VirtualBoyEmuThread() override;

    bool LoadRom(const QString& path);
    void run() override;

    void SetRunning(bool is_running);
    bool IsRunning() const {
        return running.load();
    }
    void RequestStop();
    void ExecStep();

    u64 GetTitleId() const {
        return title_id;
    }
    QString GetTitleName() const {
        return title_name;
    }

    void QueueSaveState(u32 slot);
    void QueueLoadState(u32 slot);
    void GetPerfStats(double& fps, double& speed, double& frametime_ms) const;

signals:
    void FrameReady(const QImage& frame);
    void FirstFrameDisplayed();
    void SaveStateCompleted(bool success, u32 slot, bool is_save);
    void ErrorThrown(QString message);

private:
    std::string GetSramPath() const;
    bool WriteSaveStateSlot(u32 slot);
    bool ReadSaveStateSlot(u32 slot);

    std::unique_ptr<StormVB::VirtualBoyCore> core;
    std::unique_ptr<AudioCore::Sink> audio_sink;

    QString rom_path;
    QString title_name;
    u64 title_id{0};

    std::atomic_bool running{false};
    std::atomic_bool stop_run{false};
    std::atomic_bool exec_step{false};
    std::atomic<int> pending_save_slot{-1};
    std::atomic<int> pending_load_slot{-1};
    bool first_frame_emitted{false};

    std::mutex running_mutex;
    std::condition_variable running_cv;

    Common::RingBuffer<s16, 8192, 2> audio_ring;

    mutable std::mutex perf_mutex;
    double perf_fps{0.0};
    double perf_speed{0.0};
    double perf_frametime_ms{0.0};
};

class GRenderWindow : public QWidget, public Frontend::EmuWindow {
    Q_OBJECT

public:
    GRenderWindow(QWidget* parent, EmuThread* emu_thread, Core::System& system, bool is_secondary);
    ~GRenderWindow() override;

    // EmuWindow implementation.
    void MakeCurrent() override;
    void DoneCurrent() override;
    void PollEvents() override;
    std::unique_ptr<Frontend::GraphicsContext> CreateSharedContext() const override;

    void BackupGeometry();
    void RestoreGeometry();
    void restoreGeometry(const QByteArray& geometry); // overridden
    QByteArray saveGeometry();                        // overridden

    qreal windowPixelRatio() const;

    void closeEvent(QCloseEvent* event) override;

    void resizeEvent(QResizeEvent* event) override;

    void keyPressEvent(QKeyEvent* event) override;
    void keyReleaseEvent(QKeyEvent* event) override;

    void mousePressEvent(QMouseEvent* event) override;
    void mouseMoveEvent(QMouseEvent* event) override;
    void mouseReleaseEvent(QMouseEvent* event) override;

    bool event(QEvent* event) override;

    void focusOutEvent(QFocusEvent* event) override;
    void focusInEvent(QFocusEvent* event) override;
    bool HasFocus() const {
        return has_focus;
    }

    bool InitRenderTarget();
    void InitVirtualBoyRenderTarget();
    VirtualBoyRenderWidget* GetVirtualBoyWidget() const;

    /// Destroy the previous run's child_widget which should also destroy the child_window
    void ReleaseRenderTarget();

    void CaptureScreenshot(u32 res_scale, const QString& screenshot_path,
                           std::function<void()> on_finished = {});

    std::pair<u32, u32> ScaleTouch(const QPointF pos) const;

public slots:

    void OnEmulationStarting(EmuThread* emu_thread);
    void OnEmulationStopping();
    void OnFramebufferSizeChanged();
    void SyncBezelOverlay();

signals:
    /// Emitted when the window is closed
    void Closed();

    /**
     * Emitted when the guest first calls SwapBuffers. This is used to hide the loading screen
     */
    void FirstFrameDisplayed();

    /// Emitted on mouse activity. Used to signal that the mouse should be shown if it's hidden
    void MouseActivity();

private:
    void TouchBeginEvent(const QTouchEvent* event);
    void TouchUpdateEvent(const QTouchEvent* event);
    void TouchEndEvent();

    void OnMinimalClientAreaChangeRequest(std::pair<u32, u32> minimal_size) override;

#ifdef ENABLE_OPENGL
    bool InitializeOpenGL();
    bool LoadOpenGL();
#endif
#ifdef ENABLE_VULKAN
    void InitializeVulkan();
#endif
#ifdef ENABLE_SOFTWARE_RENDERER
    void InitializeSoftware();
#endif

    QWidget* child_widget = nullptr;

    EmuThread* emu_thread;
    Core::System& system;

    /// Main context that will be shared with all other contexts that are requested.
    /// If this is used in a shared context setting, then this should not be used directly, but
    /// should instead be shared from
    static std::unique_ptr<Frontend::GraphicsContext> main_context;

    /// Temporary storage of the screenshot taken
    QImage screenshot_image;
    QByteArray geometry;
    bool first_frame = false;
    bool has_focus = false;
    std::unique_ptr<StormBezel::BezelOverlayWindow> bezel_overlay;
    QPointer<QWidget> bezel_watched_window;

protected:
    void showEvent(QShowEvent* event) override;
    void hideEvent(QHideEvent* event) override;
    void moveEvent(QMoveEvent* event) override;
    bool eventFilter(QObject* watched, QEvent* event) override;
};
