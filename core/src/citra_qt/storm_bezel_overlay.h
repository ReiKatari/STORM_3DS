// Copyright 2026 STORM TEAM
// Licensed under GPLv2 or any later version

#pragma once

#include <string>
#include <vector>
#include <QRectF>
#include <QWidget>

class QPainter;

namespace StormBezel {

struct StyleDescriptor {
    const char* key;
    const char* label;
};

const std::vector<StyleDescriptor>& GetStyleDescriptors();

std::string DetectActiveSystem(bool is_virtual_boy);

void PaintBezel(QPainter& painter, int w, int h, const std::vector<QRectF>& screens,
                const std::string& style_key, const std::string& active_system,
                int opacity_percent, const std::string& custom_png_path);

class BezelOverlayWindow final : public QWidget {
    Q_OBJECT

public:
    explicit BezelOverlayWindow(QWidget* owner_window);
    ~BezelOverlayWindow() override = default;

    void SyncToTarget(QWidget* target, const std::vector<QRectF>& logical_screens,
                      bool is_virtual_boy);
    void HideOverlay();

protected:
    void paintEvent(QPaintEvent* event) override;

private:
    std::vector<QRectF> screen_rects;
    bool virtual_boy = false;
};

} // namespace StormBezel
