// Copyright 2019-2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

#include <algorithm>
#include <cmath>
#include <functional>
#include <locale>
#include <set>
#include <sstream>
#include <unordered_map>
#include <QColorDialog>
#include <QCoreApplication>
#include <QDialog>
#include <QDialogButtonBox>
#include <QDir>
#include <QDirIterator>
#include <QDoubleSpinBox>
#include <QFile>
#include <QFileDialog>
#include <QFileInfo>
#include <QGridLayout>
#include <QHBoxLayout>
#include <QImage>
#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonObject>
#include <QLabel>
#include <QLinearGradient>
#include <QListView>
#include <QMouseEvent>
#include <QPainter>
#include <QPushButton>
#include <QScrollArea>
#include <QSlider>
#include <QVBoxLayout>
#include "citra_qt/configuration/configuration_shared.h"
#include "citra_qt/configuration/configure_enhancements.h"
#include "common/settings.h"
#include "ui_configure_enhancements.h"
#include "video_core/storm_librashader.h"
#ifdef ENABLE_OPENGL
#include "video_core/renderer_opengl/post_processing_opengl.h"
#endif

class ConfigureEnhancements::ShaderPreviewCanvas final : public QWidget {
public:
    enum class Mode {
        Split = 0,
        After = 1,
        Before = 2,
    };

    explicit ShaderPreviewCanvas(QWidget* parent = nullptr) : QWidget(parent) {
        setMinimumHeight(160);
        setMouseTracking(true);
        BuildBaseScene();
        after_image = before_image;
    }

    void SetSplitPercent(int pct) {
        split_percent = std::clamp(pct, 0, 100);
        update();
    }

    void SetMode(Mode m) {
        mode = m;
        update();
    }

    void SetEffectKey(const QString& key, const QString& display_label) {
        active_label = display_label;
        after_image = ApplyEffect(before_image, key.toLower());
        update();
    }

    std::function<void(int)> on_split_dragged;

protected:
    void mousePressEvent(QMouseEvent* event) override {
        UpdateSplitFromMouse(event->pos().x());
    }

    void mouseMoveEvent(QMouseEvent* event) override {
        if (event->buttons() & Qt::LeftButton) {
            UpdateSplitFromMouse(event->pos().x());
        }
    }

    void paintEvent(QPaintEvent*) override {
        QPainter p(this);
        p.setRenderHint(QPainter::SmoothPixmapTransform, false);
        const QRect r = rect();
        p.fillRect(r, QColor(8, 12, 18));

        const double ratio = (mode == Mode::Before) ? 1.0 : ((mode == Mode::After) ? 0.0 : split_percent / 100.0);
        const int split_x = static_cast<int>(std::round(r.width() * ratio));

        p.drawImage(r, after_image);
        if (split_x > 0) {
            p.save();
            p.setClipRect(0, 0, split_x, r.height());
            p.drawImage(r, before_image);
            p.restore();
        }

        if (mode == Mode::Split) {
            p.setPen(QPen(QColor(0, 229, 255), 2));
            p.drawLine(split_x, 0, split_x, r.height());
            p.setBrush(QColor(0, 229, 255));
            p.setPen(Qt::NoPen);
            p.drawEllipse(QPoint(split_x, r.height() / 2), 6, 6);
        }

        p.setRenderHint(QPainter::Antialiasing, true);
        QFont badge_font = font();
        badge_font.setPointSize(8);
        badge_font.setBold(true);
        p.setFont(badge_font);

        if (mode != Mode::After) {
            const QRect left_badge(8, 8, 72, 20);
            p.fillRect(left_badge, QColor(0, 0, 0, 185));
            p.setPen(Qt::white);
            p.drawText(left_badge, Qt::AlignCenter, tr("Original"));
        }
        if (mode != Mode::Before) {
            const QRect right_badge(r.width() - 88, 8, 80, 20);
            p.fillRect(right_badge, QColor(0, 229, 255, 220));
            p.setPen(QColor(4, 16, 22));
            p.drawText(right_badge, Qt::AlignCenter, tr("Preview"));
        }

        if (!active_label.isEmpty()) {
            const QRect bottom_bar(0, r.height() - 22, r.width(), 22);
            p.fillRect(bottom_bar, QColor(6, 10, 16, 200));
            p.setPen(QColor(225, 235, 245));
            p.drawText(bottom_bar.adjusted(8, 0, -8, 0), Qt::AlignVCenter | Qt::AlignLeft, active_label);
        }
    }

private:
    void UpdateSplitFromMouse(int x) {
        if (width() <= 1) {
            return;
        }
        const int pct = std::clamp(static_cast<int>(std::round((static_cast<double>(x) / width()) * 100.0)), 0, 100);
        split_percent = pct;
        if (on_split_dragged) {
            on_split_dragged(pct);
        }
        update();
    }

    void BuildBaseScene() {
        constexpr int W = 360;
        constexpr int H = 180;
        QImage img(W, H, QImage::Format_RGB32);
        QPainter p(&img);

        QLinearGradient sky(0, 0, 0, H * 0.68);
        sky.setColorAt(0.0, QColor(14, 41, 84));
        sky.setColorAt(0.55, QColor(31, 110, 140));
        sky.setColorAt(1.0, QColor(132, 167, 161));
        p.fillRect(0, 0, W, static_cast<int>(H * 0.68), sky);

        p.setBrush(QColor(255, 209, 102));
        p.setPen(Qt::NoPen);
        p.drawEllipse(264, 22, 34, 34);

        const int mtn_x[] = {0, 48, 96, 152, 224, 290, 360};
        const int mtn_h[] = {108, 66, 98, 54, 104, 70, 114};
        for (int x = 0; x < W; x += 4) {
            int seg = 0;
            while (seg < 5 && x > mtn_x[seg + 1]) {
                ++seg;
            }
            const float t = static_cast<float>(x - mtn_x[seg]) / std::max(1, mtn_x[seg + 1] - mtn_x[seg]);
            const int top_y = static_cast<int>(mtn_h[seg] + (mtn_h[seg + 1] - mtn_h[seg]) * t);
            p.fillRect(x, top_y, 4, static_cast<int>(H * 0.68) - top_y, QColor(43, 65, 98));
        }

        p.fillRect(0, 122, W, 12, QColor(46, 196, 182));
        p.fillRect(0, 134, W, H - 134, QColor(58, 90, 64));
        for (int gx = 0; gx < W; gx += 16) {
            p.fillRect(gx, 134, 16, 14, ((gx / 16) % 2 == 0) ? QColor(88, 129, 87) : QColor(52, 78, 65));
        }

        for (int i = 0; i < 4; ++i) {
            const int bx = 136 + i * 22;
            p.fillRect(bx, 74, 20, 20, (i == 1) ? QColor(244, 162, 97) : QColor(156, 74, 26));
            p.setPen(QPen(QColor(43, 27, 18), 2));
            p.drawRect(bx, 74, 20, 20);
        }

        p.setPen(Qt::NoPen);
        p.fillRect(68, 86, 18, 10, QColor(230, 57, 70));
        p.fillRect(70, 96, 14, 10, QColor(255, 221, 179));
        p.fillRect(68, 106, 18, 12, QColor(29, 53, 87));
        p.fillRect(74, 98, 4, 4, QColor(0, 229, 255));

        const QColor swatches[] = {
            QColor(255, 46, 85), QColor(255, 159, 28), QColor(255, 209, 102),
            QColor(6, 214, 160), QColor(0, 229, 255), QColor(168, 85, 247), Qt::white};
        for (int i = 0; i < 7; ++i) {
            p.fillRect(14 + i * 14, 14, 12, 12, swatches[i]);
        }

        p.setPen(QPen(Qt::white, 2));
        p.drawLine(210, 116, 258, 68);
        p.setPen(QPen(QColor(0, 229, 255), 2));
        p.drawLine(218, 116, 266, 68);

        p.fillRect(12, 152, 336, 22, QColor(11, 16, 26));
        p.setPen(Qt::white);
        QFont f = font();
        f.setPointSize(9);
        f.setBold(true);
        p.setFont(f);
        p.drawText(20, 167, QStringLiteral("3DS 60 FPS | RGB | SHARP EDGE"));

        before_image = img;
    }

    static QRgb ClampRgb(int r, int g, int b) {
        return qRgb(std::clamp(r, 0, 255), std::clamp(g, 0, 255), std::clamp(b, 0, 255));
    }

    static QImage ApplyEffect(const QImage& src, const QString& key) {
        const int w = src.width();
        const int h = src.height();
        QImage dst(w, h, QImage::Format_RGB32);

        if (key.contains(QStringLiteral("nearest")) || key.contains(QStringLiteral("pixellate")) ||
            key.contains(QStringLiteral("none"))) {
            for (int y = 0; y < h; ++y) {
                const int sy = (y / 3) * 3;
                for (int x = 0; x < w; ++x) {
                    dst.setPixel(x, y, src.pixel((x / 3) * 3, sy));
                }
            }
            return dst;
        }

        if (key.contains(QStringLiteral("crt")) || key.contains(QStringLiteral("lottes")) ||
            key.contains(QStringLiteral("geom")) || key.contains(QStringLiteral("easymode")) ||
            key.contains(QStringLiteral("hyllian")) || key.contains(QStringLiteral("aperture")) ||
            key.contains(QStringLiteral("mattias")) || key.contains(QStringLiteral("consumer")) ||
            key.contains(QStringLiteral("caligari")) || key.contains(QStringLiteral("scanline"))) {
            const float cx = w * 0.5f;
            const float cy = h * 0.5f;
            for (int y = 0; y < h; ++y) {
                const float scan = (y % 3 == 0) ? 0.58f : ((y % 3 == 1) ? 1.06f : 0.90f);
                const float dy = (y - cy) / cy;
                for (int x = 0; x < w; ++x) {
                    const float dx = (x - cx) / cx;
                    const float vig = std::clamp(1.0f - 0.22f * (dx * dx + dy * dy), 0.65f, 1.05f);
                    const QRgb px = src.pixel(x, y);
                    const int triad = x % 3;
                    const float rb = (triad == 0) ? 1.12f : 0.92f;
                    const float gb = (triad == 1) ? 1.12f : 0.92f;
                    const float bb = (triad == 2) ? 1.12f : 0.92f;
                    dst.setPixel(x, y,
                                 ClampRgb(static_cast<int>(qRed(px) * scan * vig * rb),
                                          static_cast<int>(qGreen(px) * scan * vig * gb),
                                          static_cast<int>(qBlue(px) * scan * vig * bb)));
                }
            }
            return dst;
        }

        if (key.contains(QStringLiteral("lcd")) || key.contains(QStringLiteral("dot")) ||
            key.contains(QStringLiteral("gba")) || key.contains(QStringLiteral("gbc")) ||
            key.contains(QStringLiteral("olive")) || key.contains(QStringLiteral("grayscale")) ||
            key.contains(QStringLiteral("pocket"))) {
            const bool is_olive = key.contains(QStringLiteral("olive"));
            const bool is_mono = key.contains(QStringLiteral("grayscale")) || key.contains(QStringLiteral("pocket"));
            for (int y = 0; y < h; ++y) {
                const float rdim = (y % 3 == 0) ? 0.72f : 1.04f;
                for (int x = 0; x < w; ++x) {
                    const float cdim = (x % 3 == 0) ? 0.78f : 1.04f;
                    const QRgb px = src.pixel(x, y);
                    float r = qRed(px);
                    float g = qGreen(px);
                    float b = qBlue(px);
                    if (is_olive) {
                        const float lum = 0.299f * r + 0.587f * g + 0.114f * b;
                        r = lum * 0.62f + 22.0f;
                        g = lum * 0.82f + 36.0f;
                        b = lum * 0.26f + 10.0f;
                    } else if (is_mono) {
                        const float lum = 0.299f * r + 0.587f * g + 0.114f * b;
                        r = lum;
                        g = lum * 1.02f;
                        b = lum * 0.96f;
                    } else {
                        const int sub = x % 3;
                        if (sub == 0) r *= 1.12f;
                        else if (sub == 1) g *= 1.12f;
                        else b *= 1.12f;
                    }
                    const float f = rdim * cdim;
                    dst.setPixel(x, y, ClampRgb(static_cast<int>(r * f), static_cast<int>(g * f), static_cast<int>(b * f)));
                }
            }
            return dst;
        }

        if (key.contains(QStringLiteral("fsr")) || key.contains(QStringLiteral("sharpen")) ||
            key.contains(QStringLiteral("anime4k")) || key.contains(QStringLiteral("fxaa")) ||
            key.contains(QStringLiteral("smaa"))) {
            const float amt = (key.contains(QStringLiteral("fxaa")) || key.contains(QStringLiteral("smaa"))) ? 0.45f : 0.95f;
            for (int y = 0; y < h; ++y) {
                const int ym = std::max(0, y - 1);
                const int yp = std::min(h - 1, y + 1);
                for (int x = 0; x < w; ++x) {
                    const int xm = std::max(0, x - 1);
                    const int xp = std::min(w - 1, x + 1);
                    const QRgb c = src.pixel(x, y);
                    const QRgb n = src.pixel(x, ym);
                    const QRgb s = src.pixel(x, yp);
                    const QRgb wp = src.pixel(xm, y);
                    const QRgb ep = src.pixel(xp, y);
                    const float ar = (qRed(n) + qRed(s) + qRed(wp) + qRed(ep)) * 0.25f;
                    const float ag = (qGreen(n) + qGreen(s) + qGreen(wp) + qGreen(ep)) * 0.25f;
                    const float ab = (qBlue(n) + qBlue(s) + qBlue(wp) + qBlue(ep)) * 0.25f;
                    dst.setPixel(x, y,
                                 ClampRgb(static_cast<int>(qRed(c) + (qRed(c) - ar) * amt),
                                          static_cast<int>(qGreen(c) + (qGreen(c) - ag) * amt),
                                          static_cast<int>(qBlue(c) + (qBlue(c) - ab) * amt)));
                }
            }
            return dst;
        }

        if (key.contains(QStringLiteral("vhs"))) {
            for (int y = 0; y < h; ++y) {
                const int jitter = ((y / 7) % 11 == 0) ? 4 : ((y % 5 == 0) ? -2 : 0);
                const float sn = (y % 4 == 0) ? 0.88f : 1.0f;
                for (int x = 0; x < w; ++x) {
                    const int rx = std::clamp(x + jitter + 2, 0, w - 1);
                    const int gx = std::clamp(x + jitter, 0, w - 1);
                    const int bx = std::clamp(x + jitter - 2, 0, w - 1);
                    dst.setPixel(x, y,
                                 ClampRgb(static_cast<int>(qRed(src.pixel(rx, y)) * 1.06f * sn),
                                          static_cast<int>(qGreen(src.pixel(gx, y)) * 0.96f * sn),
                                          static_cast<int>(qBlue(src.pixel(bx, y)) * 1.08f * sn)));
                }
            }
            return dst;
        }

        if (key.contains(QStringLiteral("ntsc")) || key.contains(QStringLiteral("dither"))) {
            for (int y = 0; y < h; ++y) {
                for (int x = 0; x < w; ++x) {
                    const QRgb c = src.pixel(x, y);
                    const QRgb rpx = src.pixel(std::min(w - 1, x + 1), y);
                    const QRgb bpx = src.pixel(std::max(0, x - 1), y);
                    dst.setPixel(x, y,
                                 ClampRgb(static_cast<int>((qRed(c) * 0.7f + qRed(rpx) * 0.3f) * 1.04f),
                                          qGreen(c),
                                          static_cast<int>((qBlue(c) * 0.7f + qBlue(bpx) * 0.3f) * 0.96f)));
                }
            }
            return dst;
        }

        // Smooth / xBRZ / hq2x / ScaleFX / Bilinear
        const float wgt = (key.contains(QStringLiteral("xbr")) || key.contains(QStringLiteral("hq")) ||
                           key.contains(QStringLiteral("sabr")) || key.contains(QStringLiteral("scalefx")) ||
                           key.contains(QStringLiteral("scale2x")))
                              ? 0.62f
                              : 0.45f;
        for (int y = 0; y < h; ++y) {
            const int ym = std::max(0, y - 1);
            const int yp = std::min(h - 1, y + 1);
            for (int x = 0; x < w; ++x) {
                const int xm = std::max(0, x - 1);
                const int xp = std::min(w - 1, x + 1);
                const QRgb c = src.pixel(x, y);
                const QRgb n = src.pixel(x, ym);
                const QRgb s = src.pixel(x, yp);
                const QRgb wp = src.pixel(xm, y);
                const QRgb ep = src.pixel(xp, y);
                const float ar = (qRed(n) + qRed(s) + qRed(wp) + qRed(ep)) * 0.25f;
                const float ag = (qGreen(n) + qGreen(s) + qGreen(wp) + qGreen(ep)) * 0.25f;
                const float ab = (qBlue(n) + qBlue(s) + qBlue(wp) + qBlue(ep)) * 0.25f;
                dst.setPixel(x, y,
                             ClampRgb(static_cast<int>(qRed(c) * (1.0f - wgt) + ar * wgt),
                                      static_cast<int>(qGreen(c) * (1.0f - wgt) + ag * wgt),
                                      static_cast<int>(qBlue(c) * (1.0f - wgt) + ab * wgt)));
            }
        }
        return dst;
    }

    QImage before_image;
    QImage after_image;
    QString active_label;
    int split_percent = 50;
    Mode mode = Mode::Split;
};

ConfigureEnhancements::ConfigureEnhancements(QWidget* parent)
    : QWidget(parent), ui(std::make_unique<Ui::ConfigureEnhancements>()) {
    ui->setupUi(this);
    shader_preview_canvas = new ShaderPreviewCanvas(ui->retroarch_preview_container);
    ui->verticalLayout_retroarch_preview_canvas->addWidget(shader_preview_canvas);
    shader_preview_canvas->on_split_dragged = [this](int pct) {
        ui->retroarch_preview_split_slider->blockSignals(true);
        ui->retroarch_preview_split_slider->setValue(pct);
        ui->retroarch_preview_split_slider->blockSignals(false);
    };
    LoadShaderCatalog();
    PopulateShaderCategoryCombo();
    PopulateShaderCatalogCombo();
    PopulateRender3dComboBox();

    SetupPerGameUI();
    SetConfiguration();

    const auto graphics_api = Settings::GetWorkingGraphicsAPI();
    const bool hardware_graphics = graphics_api != Settings::GraphicsAPI::Software;
    ui->resolution_factor_combobox->setEnabled(hardware_graphics);
    ui->antialiasing_combobox->setEnabled(hardware_graphics);

    // TODO(wunk): MSAA requires GPU capabilities to be understood at config-time before the backend
    // has actually been created. Disable all UI MSAA options until this feature is available.
    // Hide all AntiAliasing options that involve MSAA.
    QListView* combobox_view = qobject_cast<QListView*>(ui->antialiasing_combobox->view());
    for (int item_index = 0; item_index < ui->antialiasing_combobox->count(); ++item_index) {
        if (Settings::GetAntiAliasingSampleCount(
                static_cast<Settings::AntiAliasingMethod>(item_index)) > 1) {
            combobox_view->setRowHidden(item_index, true);
            ui->antialiasing_combobox->setItemData(item_index, 0, Qt::UserRole - 1);
        }
    }

    connect(ui->render_3d_combobox, qOverload<int>(&QComboBox::currentIndexChanged), this,
            [this](int currentIndex) {
                const auto option = static_cast<Settings::StereoRenderOption>(
                    ui->render_3d_combobox->itemData(currentIndex).toInt());
                if (option == Settings::StereoRenderOption::GyroParallax &&
                    ui->factor_3d->value() == 0) {
                    ui->factor_3d->setValue(50);
                }
                updateShaders(option);
            });

    ui->toggle_preload_textures->setEnabled(ui->toggle_custom_textures->isChecked());
    ui->toggle_async_custom_loading->setEnabled(ui->toggle_custom_textures->isChecked());
    connect(ui->toggle_custom_textures, &QCheckBox::toggled, this, [this] {
        ui->toggle_preload_textures->setEnabled(ui->toggle_custom_textures->isChecked());
        ui->toggle_async_custom_loading->setEnabled(ui->toggle_custom_textures->isChecked());
        if (!ui->toggle_preload_textures->isEnabled())
            ui->toggle_preload_textures->setChecked(false);
    });

    auto syncRetroArchUiEnabled = [this] {
        const bool enabled = ui->retroarch_shader_enable->isChecked();
        const bool has_path = !ui->retroarch_shader_path->text().trimmed().isEmpty();
        ui->retroarch_shader_category_combobox->setEnabled(enabled || ui->retroarch_shader_catalog_combobox->count() > 0);
        ui->retroarch_shader_catalog_combobox->setEnabled(ui->retroarch_shader_catalog_combobox->count() > 0);
        ui->retroarch_shader_path->setEnabled(enabled);
        ui->retroarch_shader_browse->setEnabled(enabled);
        ui->retroarch_shader_clear->setEnabled(enabled && has_path);
        ui->retroarch_shader_filter_combobox->setEnabled(enabled);
        ui->retroarch_shader_scale_combobox->setEnabled(enabled);
        ui->retroarch_shader_params_button->setEnabled(enabled && has_path);
        ui->retroarch_shader_clear_history->setEnabled(enabled && has_path);
        UpdateRetroArchStatusLabel();
        UpdateShaderPreview();
    };
    connect(ui->retroarch_shader_category_combobox, qOverload<int>(&QComboBox::currentIndexChanged),
            this, [this](int) {
                PopulateShaderCatalogCombo();
                UpdateShaderPreview();
            });
    connect(ui->retroarch_shader_catalog_combobox, qOverload<int>(&QComboBox::currentIndexChanged),
            this, [this](int idx) {
                if (idx < 0) {
                    UpdateShaderPreview();
                    return;
                }
                const int item_idx = ui->retroarch_shader_catalog_combobox->itemData(idx).toInt();
                if (item_idx >= 0 && item_idx < static_cast<int>(shader_catalog_items.size())) {
                    const auto& entry = shader_catalog_items[item_idx];
                    if (!entry.resolved_file_path.isEmpty()) {
                        ui->retroarch_shader_path->setText(QDir::toNativeSeparators(entry.resolved_file_path));
                        ui->retroarch_shader_enable->setChecked(true);
                    }
                }
                UpdateShaderPreview();
            });
    connect(ui->retroarch_preview_mode_combobox, qOverload<int>(&QComboBox::currentIndexChanged),
            this, [this](int idx) {
                if (!shader_preview_canvas) {
                    return;
                }
                const auto mode = static_cast<ShaderPreviewCanvas::Mode>(std::clamp(idx, 0, 2));
                shader_preview_canvas->SetMode(mode);
                ui->retroarch_preview_split_slider->setEnabled(mode == ShaderPreviewCanvas::Mode::Split);
            });
    connect(ui->retroarch_preview_split_slider, &QSlider::valueChanged, this, [this](int pct) {
        if (shader_preview_canvas) {
            shader_preview_canvas->SetSplitPercent(pct);
        }
    });
    connect(ui->texture_filter_combobox, qOverload<int>(&QComboBox::currentIndexChanged), this,
            [this](int) { UpdateShaderPreview(); });
    connect(ui->toggle_linear_filter, &QCheckBox::toggled, this,
            [this](bool) { UpdateShaderPreview(); });
    connect(ui->retroarch_shader_enable, &QCheckBox::toggled, this,
            [this, syncRetroArchUiEnabled](bool checked) {
                if (checked && ui->fsr_mode_combobox->currentIndex() != 0) {
                    ui->fsr_mode_combobox->setCurrentIndex(0);
                }
                syncRetroArchUiEnabled();
            });
    connect(ui->retroarch_shader_path, &QLineEdit::textChanged, this, syncRetroArchUiEnabled);
    connect(ui->retroarch_shader_browse, &QPushButton::clicked, this, [this] {
        QString start_dir = QCoreApplication::applicationDirPath() + QStringLiteral("/shaders");
        if (!QDir(start_dir).exists()) {
            start_dir = QCoreApplication::applicationDirPath();
        }
        const QString current = ui->retroarch_shader_path->text().trimmed();
        if (!current.isEmpty()) {
            start_dir = QFileInfo(current).absolutePath();
        }
        const QString picked = QFileDialog::getOpenFileName(
            this, tr("Select RetroArch Shader"), start_dir,
            tr("RetroArch Shaders (*.slangp *.slang *.glslp *.glsl);;All Files (*)"));
        if (!picked.isEmpty()) {
            ui->retroarch_shader_path->setText(QDir::toNativeSeparators(picked));
            ui->retroarch_shader_enable->setChecked(true);
        }
    });
    connect(ui->retroarch_shader_clear, &QPushButton::clicked, this, [this] {
        ui->retroarch_shader_path->clear();
        pending_librashader_parameters.clear();
    });
    connect(ui->retroarch_shader_params_button, &QPushButton::clicked, this,
            &ConfigureEnhancements::OpenRetroArchParametersDialog);
    connect(ui->retroarch_shader_clear_history, &QPushButton::clicked, this, [this] {
        VideoCore::StormLibrashader::RequestClearHistory();
        UpdateRetroArchStatusLabel();
    });

    auto syncFsrUi = [this] {
        const bool active = ui->fsr_mode_combobox->currentIndex() != 0;
        ui->fsr_quality_combobox->setEnabled(active);
        ui->fsr_sharpness_slider->setEnabled(active);
        ui->fsr_sharpness_value_label->setEnabled(active);
        ui->fsr_sharpness_value_label->setText(
            QStringLiteral("%1%").arg(ui->fsr_sharpness_slider->value()));
        UpdateShaderPreview();
    };
    connect(ui->fsr_mode_combobox, qOverload<int>(&QComboBox::currentIndexChanged), this,
            [this, syncFsrUi](int idx) {
                if (idx != 0 && ui->retroarch_shader_enable->isChecked()) {
                    ui->retroarch_shader_enable->setChecked(false);
                }
                syncFsrUi();
            });
    connect(ui->fsr_quality_combobox, qOverload<int>(&QComboBox::currentIndexChanged), this,
            [this, syncFsrUi](int index) {
                static constexpr int kPresetSharpness[] = {15, 30, 50, 65, 80, 90};
                if (index >= 0 && index < 6) {
                    ui->fsr_sharpness_slider->blockSignals(true);
                    ui->fsr_sharpness_slider->setValue(kPresetSharpness[index]);
                    ui->fsr_sharpness_slider->blockSignals(false);
                }
                syncFsrUi();
            });
    connect(ui->fsr_sharpness_slider, &QSlider::valueChanged, this,
            [syncFsrUi](int) {
                syncFsrUi();
            });
    syncFsrUi();
    syncRetroArchUiEnabled();
}

ConfigureEnhancements::~ConfigureEnhancements() = default;

void ConfigureEnhancements::SetConfiguration() {

    if (!Settings::IsConfiguringGlobal()) {
        ConfigurationShared::SetPerGameSetting(ui->resolution_factor_combobox,
                                               &Settings::values.resolution_factor);
        ConfigurationShared::SetPerGameSetting(ui->antialiasing_combobox,
                                               &Settings::values.antialiasing);
        ConfigurationShared::SetPerGameSetting(ui->texture_filter_combobox,
                                               &Settings::values.texture_filter);
        ConfigurationShared::SetHighlight(ui->widget_texture_filter,
                                          !Settings::values.texture_filter.UsingGlobal());
    } else {
        ui->resolution_factor_combobox->setCurrentIndex(
            Settings::values.resolution_factor.GetValue());
        ui->antialiasing_combobox->setCurrentIndex(
            static_cast<int>(Settings::values.antialiasing.GetValue()));
        ui->texture_filter_combobox->setCurrentIndex(
            static_cast<int>(Settings::values.texture_filter.GetValue()));
    }

    const int render_3d_value = static_cast<int>(Settings::values.render_3d.GetValue());
    const int render_3d_idx = ui->render_3d_combobox->findData(render_3d_value);
    ui->render_3d_combobox->setCurrentIndex(std::max(0, render_3d_idx));
    ui->swap_eyes_3d->setChecked(Settings::values.swap_eyes_3d.GetValue());
    ui->factor_3d->setValue(Settings::values.factor_3d.GetValue());
    ui->mono_rendering_eye->setCurrentIndex(
        static_cast<int>(Settings::values.mono_render_option.GetValue()));
    updateShaders(Settings::values.render_3d.GetValue());
    ui->toggle_linear_filter->setChecked(Settings::values.filter_mode.GetValue());
    ui->use_integer_scaling->setChecked(Settings::values.use_integer_scaling.GetValue());
    ui->toggle_dump_textures->setChecked(Settings::values.dump_textures.GetValue());
    ui->toggle_custom_textures->setChecked(Settings::values.custom_textures.GetValue());
    ui->toggle_preload_textures->setChecked(Settings::values.preload_textures.GetValue());
    ui->toggle_async_custom_loading->setChecked(Settings::values.async_custom_loading.GetValue());
    ui->disable_right_eye_render->setChecked(Settings::values.disable_right_eye_render.GetValue());
    ui->retroarch_shader_enable->setChecked(Settings::values.librashader_enabled.GetValue());
    ui->retroarch_shader_path->setText(
        QString::fromStdString(Settings::values.librashader_preset_path.GetValue()));
    pending_librashader_parameters = Settings::values.librashader_parameters.GetValue();
    ui->retroarch_shader_filter_combobox->setCurrentIndex(
        std::clamp(Settings::values.librashader_filter_mode.GetValue(), 0, 2));
    ui->retroarch_shader_scale_combobox->setCurrentIndex(
        std::clamp(Settings::values.librashader_scale_mode.GetValue(), 0, 4));
    UpdateRetroArchStatusLabel();

    ui->fsr_mode_combobox->blockSignals(true);
    ui->fsr_quality_combobox->blockSignals(true);
    ui->fsr_sharpness_slider->blockSignals(true);
    ui->fsr_mode_combobox->setCurrentIndex(
        std::clamp(static_cast<int>(Settings::values.fsr_mode.GetValue()), 0, 2));
    ui->fsr_quality_combobox->setCurrentIndex(
        std::clamp(static_cast<int>(Settings::values.fsr_quality_preset.GetValue()), 0, 5));
    ui->fsr_sharpness_slider->setValue(
        std::clamp<int>(static_cast<int>(Settings::GetEffectiveFsrSharpness()), 0, 100));
    ui->fsr_sharpness_value_label->setText(
        QStringLiteral("%1%").arg(ui->fsr_sharpness_slider->value()));
    ui->frame_generation_checkbox->setChecked(Settings::values.frame_generation_enabled.GetValue());
    ui->fsr_mode_combobox->blockSignals(false);
    ui->fsr_quality_combobox->blockSignals(false);
    ui->fsr_sharpness_slider->blockSignals(false);
    const bool fsr_active = ui->fsr_mode_combobox->currentIndex() != 0;
    ui->fsr_quality_combobox->setEnabled(fsr_active);
    ui->fsr_sharpness_slider->setEnabled(fsr_active);
    ui->fsr_sharpness_value_label->setEnabled(fsr_active);
    ui->label_2ds_3d_notice->setVisible(Settings::Is2DSProfileActive());
    ui->vb_color_palette_combobox->setCurrentIndex(
        std::clamp(Settings::values.vb_color_palette.GetValue(), 0, 6));
    ui->vb_anaglyph_preset_combobox->setCurrentIndex(
        std::clamp(Settings::values.vb_anaglyph_preset.GetValue(), 0, 3));
    PopulateShaderCatalogCombo();
    UpdateShaderPreview();
}

void ConfigureEnhancements::updateShaders(Settings::StereoRenderOption stereo_option) {
    ui->shader_combobox->clear();
    ui->shader_combobox->setEnabled(true);

    if (stereo_option == Settings::StereoRenderOption::Interlaced ||
        stereo_option == Settings::StereoRenderOption::ReverseInterlaced) {
        ui->shader_combobox->addItem(QStringLiteral("Horizontal (builtin)"));
        ui->shader_combobox->setCurrentIndex(0);
        ui->shader_combobox->setEnabled(false);
        return;
    }

    std::string current_shader;
    if (stereo_option == Settings::StereoRenderOption::Anaglyph) {
        ui->shader_combobox->addItem(QStringLiteral("Dubois (builtin)"));
        current_shader = Settings::values.anaglyph_shader_name.GetValue();
    } else {
        ui->shader_combobox->addItem(QStringLiteral("None (builtin)"));
        current_shader = Settings::values.pp_shader_name.GetValue();
    }

    ui->shader_combobox->setCurrentIndex(0);

#ifdef ENABLE_OPENGL
    for (const auto& shader : OpenGL::GetPostProcessingShaderList(
             stereo_option == Settings::StereoRenderOption::Anaglyph)) {
        ui->shader_combobox->addItem(QString::fromStdString(shader));
        if (current_shader == shader)
            ui->shader_combobox->setCurrentIndex(ui->shader_combobox->count() - 1);
    }
#endif
}

void ConfigureEnhancements::PopulateRender3dComboBox() {
    const QVariant prev_data = ui->render_3d_combobox->currentData();
    ui->render_3d_combobox->blockSignals(true);
    ui->render_3d_combobox->clear();
    ui->render_3d_combobox->addItem(tr("Off"),
                                    static_cast<int>(Settings::StereoRenderOption::Off));
    ui->render_3d_combobox->addItem(
        tr("3D Depth Parallax (Single Screen)"),
        static_cast<int>(Settings::StereoRenderOption::GyroParallax));
    ui->render_3d_combobox->addItem(tr("Anaglyph"),
                                    static_cast<int>(Settings::StereoRenderOption::Anaglyph));
    ui->render_3d_combobox->addItem(tr("Side by Side"),
                                    static_cast<int>(Settings::StereoRenderOption::SideBySide));
    ui->render_3d_combobox->addItem(
        tr("Side by Side Full Width"),
        static_cast<int>(Settings::StereoRenderOption::SideBySideFull));
    ui->render_3d_combobox->addItem(tr("Interlaced"),
                                    static_cast<int>(Settings::StereoRenderOption::Interlaced));
    ui->render_3d_combobox->addItem(
        tr("Reverse Interlaced"),
        static_cast<int>(Settings::StereoRenderOption::ReverseInterlaced));
    ui->render_3d_combobox->addItem(tr("Cardboard VR"),
                                    static_cast<int>(Settings::StereoRenderOption::CardboardVR));
    if (prev_data.isValid()) {
        const int idx = ui->render_3d_combobox->findData(prev_data);
        if (idx >= 0) {
            ui->render_3d_combobox->setCurrentIndex(idx);
        }
    }
    ui->render_3d_combobox->blockSignals(false);
}

void ConfigureEnhancements::RetranslateUI() {
    ui->retranslateUi(this);
    PopulateShaderCategoryCombo();
    PopulateShaderCatalogCombo();
    PopulateRender3dComboBox();
    UpdateShaderPreview();
}

void ConfigureEnhancements::LoadShaderCatalog() {
    shader_catalog_items.clear();
    const QString app_dir = QCoreApplication::applicationDirPath();
    const QString cur_dir = QDir::currentPath();
    const QStringList candidate_dirs = {
        app_dir + QStringLiteral("/shaders"),
        app_dir + QStringLiteral("/../dist/windows/shaders"),
        app_dir + QStringLiteral("/../../dist/windows/shaders"),
        app_dir + QStringLiteral("/core/dist/shaders"),
        cur_dir + QStringLiteral("/shaders"),
        cur_dir + QStringLiteral("/dist/windows/shaders"),
        cur_dir + QStringLiteral("/core/dist/shaders"),
    };

    QString primary_shader_dir;
    QString catalog_json_path;
    for (const QString& dir : candidate_dirs) {
        if (primary_shader_dir.isEmpty() && QDir(dir).exists()) {
            primary_shader_dir = QDir(dir).absolutePath();
        }
        const QString json_candidate = dir + QStringLiteral("/shaders_catalog.json");
        if (QFileInfo::exists(json_candidate)) {
            catalog_json_path = QFileInfo(json_candidate).absoluteFilePath();
            primary_shader_dir = QFileInfo(json_candidate).absolutePath();
            break;
        }
    }

    auto resolve_shader_file = [&](const QString& rel_path, const QString& fallback_path) -> QString {
        for (const QString& dir : candidate_dirs) {
            if (!QDir(dir).exists()) {
                continue;
            }
            if (!rel_path.isEmpty()) {
                const QString p1 = dir + QLatin1Char('/') + rel_path;
                if (QFileInfo::exists(p1)) {
                    return QFileInfo(p1).absoluteFilePath();
                }
            }
            if (!fallback_path.isEmpty()) {
                const QString p2 = dir + QLatin1Char('/') + fallback_path;
                if (QFileInfo::exists(p2)) {
                    return QFileInfo(p2).absoluteFilePath();
                }
            }
        }
        return QString();
    };

    auto norm_path = [](const QString& p) -> QString {
        return QDir::cleanPath(QDir::fromNativeSeparators(p.trimmed())).toLower();
    };
    auto extract_stem = [](const QString& p) -> QString {
        return QFileInfo(p).completeBaseName().toLower();
    };

    static const std::set<QString> kBundledAliasStems = {
        QStringLiteral("dot"),
        QStringLiteral("lcd3x"),
        QStringLiteral("lcd3x-sharp"),
        QStringLiteral("lcd-grid-v2"),
        QStringLiteral("crt-lottes"),
        QStringLiteral("crt-lottes-fast"),
        QStringLiteral("crt-geom"),
        QStringLiteral("crt-geom-mini"),
        QStringLiteral("crt-easymode"),
        QStringLiteral("zfast-crt"),
        QStringLiteral("crt-scanlines"),
        QStringLiteral("vhs-retro"),
        QStringLiteral("sabr-v3"),
        QStringLiteral("xbrz-smooth"),
        QStringLiteral("saturn-ntsc-composite"),
        QStringLiteral("nearest"),
        QStringLiteral("bilinear"),
        QStringLiteral("stock"),
    };

    std::set<QString> seen_ids;
    std::set<QString> seen_paths;
    std::set<QString> seen_rel_paths;
    std::set<QString> seen_stems;
    if (!catalog_json_path.isEmpty()) {
        QFile f(catalog_json_path);
        if (f.open(QIODevice::ReadOnly)) {
            const QJsonDocument doc = QJsonDocument::fromJson(f.readAll());
            if (doc.isArray()) {
                const QJsonArray arr = doc.array();
                for (const QJsonValue& val : arr) {
                    if (!val.isObject()) {
                        continue;
                    }
                    const QJsonObject obj = val.toObject();
                    ShaderCatalogItem item;
                    item.id = obj.value(QStringLiteral("id")).toString().trimmed();
                    item.name = obj.value(QStringLiteral("name")).toString().trimmed();
                    item.group = obj.value(QStringLiteral("group"))
                                     .toString(obj.value(QStringLiteral("category")).toString(QStringLiteral("pixel")));
                    item.preset_rel_path = obj.value(QStringLiteral("presetPath")).toString().trimmed();
                    const QString fallback = obj.value(QStringLiteral("slangpFallback")).toString().trimmed();
                    item.ds_builtin = obj.value(QStringLiteral("dsBuiltin")).toString().trimmed();
                    item.featured = obj.value(QStringLiteral("featured")).toBool(false);
                    item.resolved_file_path = resolve_shader_file(item.preset_rel_path, fallback);

                    const QString id_key = item.id.toLower();
                    const QString norm_resolved = norm_path(item.resolved_file_path);
                    const QString norm_rel = norm_path(item.preset_rel_path);
                    const QString norm_fallback = norm_path(fallback);

                    if (!id_key.isEmpty() && seen_ids.count(id_key) > 0) {
                        continue;
                    }
                    if (!norm_resolved.isEmpty() && seen_paths.count(norm_resolved) > 0) {
                        continue;
                    }
                    if (!norm_rel.isEmpty() && seen_rel_paths.count(norm_rel) > 0) {
                        continue;
                    }

                    if (!id_key.isEmpty()) {
                        seen_ids.insert(id_key);
                    }
                    if (!norm_resolved.isEmpty()) {
                        seen_paths.insert(norm_resolved);
                        seen_stems.insert(extract_stem(norm_resolved));
                    }
                    if (!norm_rel.isEmpty()) {
                        seen_rel_paths.insert(norm_rel);
                        seen_stems.insert(extract_stem(norm_rel));
                    }
                    if (!norm_fallback.isEmpty()) {
                        seen_rel_paths.insert(norm_fallback);
                        seen_stems.insert(extract_stem(norm_fallback));
                    }
                    if (!item.name.isEmpty()) {
                        shader_catalog_items.push_back(std::move(item));
                    }
                }
            }
        }
    }

    if (!primary_shader_dir.isEmpty()) {
        QDirIterator it(primary_shader_dir,
                        {QStringLiteral("*.slangp"), QStringLiteral("*.glslp")},
                        QDir::Files, QDirIterator::Subdirectories);
        const QDir base_dir(primary_shader_dir);
        while (it.hasNext()) {
            const QString abs_path = QFileInfo(it.next()).absoluteFilePath();
            const QString norm_abs = norm_path(abs_path);
            const QString rel_path = norm_path(base_dir.relativeFilePath(abs_path));
            const QString stem = extract_stem(norm_abs);
            if (seen_paths.count(norm_abs) > 0 || seen_rel_paths.count(rel_path) > 0 ||
                seen_stems.count(stem) > 0 || kBundledAliasStems.count(stem) > 0) {
                continue;
            }
            seen_paths.insert(norm_abs);
            seen_rel_paths.insert(rel_path);
            seen_stems.insert(stem);
            ShaderCatalogItem custom;
            custom.id = QStringLiteral("custom_") + rel_path;
            custom.preset_rel_path = base_dir.relativeFilePath(abs_path);
            custom.name = QFileInfo(abs_path).completeBaseName();
            custom.group = QStringLiteral("custom");
            custom.resolved_file_path = abs_path;
            shader_catalog_items.push_back(std::move(custom));
        }
    }
}

void ConfigureEnhancements::PopulateShaderCategoryCombo() {
    const QString prev = ui->retroarch_shader_category_combobox->currentData().toString();
    ui->retroarch_shader_category_combobox->blockSignals(true);
    ui->retroarch_shader_category_combobox->clear();
    ui->retroarch_shader_category_combobox->addItem(tr("All"), QStringLiteral("all"));
    ui->retroarch_shader_category_combobox->addItem(tr("Featured"), QStringLiteral("featured"));
    ui->retroarch_shader_category_combobox->addItem(tr("Handheld (LCD)"), QStringLiteral("handheld"));
    ui->retroarch_shader_category_combobox->addItem(tr("CRT"), QStringLiteral("crt"));
    ui->retroarch_shader_category_combobox->addItem(tr("Pixel Art"), QStringLiteral("pixel"));
    ui->retroarch_shader_category_combobox->addItem(tr("Upscale & AA"), QStringLiteral("upscale_aa"));
    ui->retroarch_shader_category_combobox->addItem(tr("Analog FX"), QStringLiteral("analog_fx"));
    ui->retroarch_shader_category_combobox->addItem(tr("Custom"), QStringLiteral("custom"));
    const int idx = prev.isEmpty() ? 0 : ui->retroarch_shader_category_combobox->findData(prev);
    ui->retroarch_shader_category_combobox->setCurrentIndex(std::max(0, idx));
    ui->retroarch_shader_category_combobox->blockSignals(false);
}

void ConfigureEnhancements::PopulateShaderCatalogCombo() {
    const QString cat = ui->retroarch_shader_category_combobox->currentData().toString();
    const QString active_path =
        QDir::cleanPath(QDir::fromNativeSeparators(ui->retroarch_shader_path->text().trimmed())).toLower();
    ui->retroarch_shader_catalog_combobox->blockSignals(true);
    ui->retroarch_shader_catalog_combobox->clear();
    ui->retroarch_shader_catalog_combobox->addItem(tr("-- Select Shader Preset --"), -1);

    int matched_idx = 0;
    for (int i = 0; i < static_cast<int>(shader_catalog_items.size()); ++i) {
        const auto& entry = shader_catalog_items[i];
        const bool match = (cat.isEmpty() || cat == QStringLiteral("all")) ||
                           (cat == QStringLiteral("featured") && entry.featured) ||
                           (entry.group == cat);
        if (!match) {
            continue;
        }
        ui->retroarch_shader_catalog_combobox->addItem(entry.name, i);
        if (matched_idx == 0 && !active_path.isEmpty()) {
            const QString resolved_norm =
                entry.resolved_file_path.isEmpty()
                    ? QString()
                    : QDir::cleanPath(QDir::fromNativeSeparators(entry.resolved_file_path)).toLower();
            const QString rel_norm =
                entry.preset_rel_path.isEmpty()
                    ? QString()
                    : QDir::cleanPath(QDir::fromNativeSeparators(entry.preset_rel_path)).toLower();
            const bool exact_resolved = !resolved_norm.isEmpty() && resolved_norm == active_path;
            const bool exact_rel = !rel_norm.isEmpty() &&
                                   (active_path == rel_norm || active_path.endsWith(QLatin1Char('/') + rel_norm));
            if (exact_resolved || exact_rel) {
                matched_idx = ui->retroarch_shader_catalog_combobox->count() - 1;
            }
        }
    }
    ui->retroarch_shader_catalog_combobox->setCurrentIndex(matched_idx);
    ui->retroarch_shader_catalog_combobox->blockSignals(false);
}

void ConfigureEnhancements::UpdateShaderPreview() {
    if (!shader_preview_canvas) {
        return;
    }
    QString effect_key;
    QString label;
    const int catalog_idx = ui->retroarch_shader_catalog_combobox->currentData().toInt();
    if (ui->retroarch_shader_enable->isChecked()) {
        const QString raw_path = ui->retroarch_shader_path->text().trimmed();
        if (catalog_idx >= 0 && catalog_idx < static_cast<int>(shader_catalog_items.size())) {
            const auto& entry = shader_catalog_items[catalog_idx];
            effect_key = entry.id + QLatin1Char('|') + entry.preset_rel_path + QLatin1Char('|') + entry.ds_builtin;
            label = entry.name;
        } else if (!raw_path.isEmpty()) {
            effect_key = raw_path;
            label = QFileInfo(raw_path).completeBaseName();
        }
    }
    if (effect_key.isEmpty()) {
        const int fsr_idx = ui->fsr_mode_combobox->currentIndex();
        const int tex_idx = ui->texture_filter_combobox->currentIndex();
        if (fsr_idx > 0) {
            effect_key = QStringLiteral("fsr");
            label = ui->fsr_mode_combobox->currentText();
        } else if (tex_idx > 0) {
            effect_key = ui->texture_filter_combobox->currentText();
            label = effect_key;
        } else if (ui->toggle_linear_filter->isChecked()) {
            effect_key = QStringLiteral("bilinear");
            label = tr("Linear Filtering");
        } else {
            effect_key = QStringLiteral("nearest");
            label = tr("Nearest (Original)");
        }
    }
    shader_preview_canvas->SetEffectKey(effect_key, label);
}

void ConfigureEnhancements::ApplyConfiguration() {
    ConfigurationShared::ApplyPerGameSetting(&Settings::values.resolution_factor,
                                             ui->resolution_factor_combobox);
    ConfigurationShared::ApplyPerGameSetting(&Settings::values.antialiasing,
                                             ui->antialiasing_combobox);
    Settings::values.render_3d = static_cast<Settings::StereoRenderOption>(
        ui->render_3d_combobox->currentData().toInt());
    Settings::values.swap_eyes_3d = ui->swap_eyes_3d->isChecked();
    Settings::values.factor_3d = ui->factor_3d->value();
    Settings::values.mono_render_option =
        static_cast<Settings::MonoRenderOption>(ui->mono_rendering_eye->currentIndex());
    if (Settings::values.render_3d.GetValue() == Settings::StereoRenderOption::Anaglyph) {
        Settings::values.anaglyph_shader_name =
            ui->shader_combobox->itemText(ui->shader_combobox->currentIndex()).toStdString();
    } else if (Settings::values.render_3d.GetValue() == Settings::StereoRenderOption::Off) {
        Settings::values.pp_shader_name =
            ui->shader_combobox->itemText(ui->shader_combobox->currentIndex()).toStdString();
    }
    Settings::values.disable_right_eye_render = ui->disable_right_eye_render->isChecked();

    ConfigurationShared::ApplyPerGameSetting(&Settings::values.filter_mode,
                                             ui->toggle_linear_filter, linear_filter);
    ConfigurationShared::ApplyPerGameSetting(&Settings::values.use_integer_scaling,
                                             ui->use_integer_scaling, use_integer_scaling);
    ConfigurationShared::ApplyPerGameSetting(&Settings::values.texture_filter,
                                             ui->texture_filter_combobox);
    ConfigurationShared::ApplyPerGameSetting(&Settings::values.dump_textures,
                                             ui->toggle_dump_textures, dump_textures);
    ConfigurationShared::ApplyPerGameSetting(&Settings::values.custom_textures,
                                             ui->toggle_custom_textures, custom_textures);
    ConfigurationShared::ApplyPerGameSetting(&Settings::values.preload_textures,
                                             ui->toggle_preload_textures, preload_textures);
    ConfigurationShared::ApplyPerGameSetting(&Settings::values.async_custom_loading,
                                             ui->toggle_async_custom_loading, async_custom_loading);
    ConfigurationShared::ApplyPerGameSetting(&Settings::values.disable_right_eye_render,
                                             ui->disable_right_eye_render,
                                             disable_right_eye_render);
    if (Settings::IsConfiguringGlobal()) {
        const bool next_enabled = ui->retroarch_shader_enable->isChecked();
        const std::string next_path =
            QDir::toNativeSeparators(ui->retroarch_shader_path->text().trimmed()).toStdString();
        const int next_filter = std::clamp(ui->retroarch_shader_filter_combobox->currentIndex(), 0, 2);
        const int next_scale = std::clamp(ui->retroarch_shader_scale_combobox->currentIndex(), 0, 4);
        const bool changed = (Settings::values.librashader_enabled.GetValue() != next_enabled) ||
                             (Settings::values.librashader_preset_path.GetValue() != next_path) ||
                             (Settings::values.librashader_filter_mode.GetValue() != next_filter) ||
                             (Settings::values.librashader_scale_mode.GetValue() != next_scale);
        Settings::values.librashader_enabled.SetValue(next_enabled);
        Settings::values.librashader_preset_path.SetValue(next_path);
        Settings::values.librashader_parameters.SetValue(pending_librashader_parameters);
        Settings::values.librashader_filter_mode.SetValue(next_filter);
        Settings::values.librashader_scale_mode.SetValue(next_scale);
        if (changed) {
            VideoCore::StormLibrashader::RequestReload();
        }
        Settings::values.fsr_mode.SetValue(
            static_cast<Settings::FsrMode>(std::clamp(ui->fsr_mode_combobox->currentIndex(), 0, 2)));
        Settings::values.fsr_quality_preset.SetValue(static_cast<Settings::FsrQualityPreset>(
            std::clamp(ui->fsr_quality_combobox->currentIndex(), 0, 5)));
        Settings::values.fsr_sharpness.SetValue(
            static_cast<u32>(std::clamp(ui->fsr_sharpness_slider->value(), 0, 100)));
        Settings::values.frame_generation_enabled.SetValue(
            ui->frame_generation_checkbox->isChecked());
        Settings::values.vb_color_palette.SetValue(
            std::clamp(ui->vb_color_palette_combobox->currentIndex(), 0, 6));
        Settings::values.vb_anaglyph_preset.SetValue(
            std::clamp(ui->vb_anaglyph_preset_combobox->currentIndex(), 0, 3));
    }
}

void ConfigureEnhancements::UpdateRetroArchStatusLabel() {
    if (!ui->retroarch_shader_enable->isChecked()) {
        ui->retroarch_shader_status->setText(tr("RetroArch shaders disabled."));
        return;
    }
    if (!VideoCore::StormLibrashader::IsLibraryAvailable()) {
        ui->retroarch_shader_status->setText(
            tr("librashader.dll not found next to executable."));
        return;
    }
    const std::string summary = VideoCore::StormLibrashader::GetLastDiagnosticSummary();
    if (!summary.empty()) {
        ui->retroarch_shader_status->setText(QString::fromStdString(summary));
    } else if (ui->retroarch_shader_path->text().trimmed().isEmpty()) {
        ui->retroarch_shader_status->setText(
            tr("Librashader ready. Select a .slangp preset."));
    } else {
        ui->retroarch_shader_status->setText(tr("Librashader ready."));
    }
}

void ConfigureEnhancements::OpenRetroArchParametersDialog() {
    const std::string path =
        QDir::toNativeSeparators(ui->retroarch_shader_path->text().trimmed()).toStdString();
    if (path.empty()) {
        return;
    }
    const auto params = VideoCore::StormLibrashader::QueryPresetParameters(path);
    std::unordered_map<std::string, float> overrides;
    for (const auto& [k, v] :
         VideoCore::StormLibrashader::ParseParameterOverrides(pending_librashader_parameters)) {
        overrides[k] = v;
    }

    QDialog dialog(this);
    dialog.setWindowTitle(tr("RetroArch Shader Parameters"));
    dialog.resize(480, 420);
    auto* main_layout = new QVBoxLayout(&dialog);

    if (params.empty()) {
        main_layout->addWidget(
            new QLabel(tr("No adjustable parameters reported for this preset."), &dialog));
        auto* buttons = new QDialogButtonBox(QDialogButtonBox::Close, &dialog);
        connect(buttons, &QDialogButtonBox::rejected, &dialog, &QDialog::reject);
        main_layout->addWidget(buttons);
        dialog.exec();
        return;
    }

    auto* scroll = new QScrollArea(&dialog);
    scroll->setWidgetResizable(true);
    auto* container = new QWidget(scroll);
    auto* grid = new QGridLayout(container);

    struct RowBinding {
        std::string name;
        float initial;
        float min_val;
        float step_val;
        QSlider* slider;
        QDoubleSpinBox* spin;
    };
    std::vector<RowBinding> bindings;
    bindings.reserve(params.size());

    auto serialize = [&]() -> std::string {
        std::ostringstream oss;
        oss.imbue(std::locale::classic());
        bool first = true;
        for (const auto& b : bindings) {
            const float val = static_cast<float>(b.spin->value());
            if (std::abs(val - b.initial) > 1e-4f) {
                if (!first) {
                    oss << '\n';
                }
                oss << b.name << '=' << val;
                first = false;
            }
        }
        return oss.str();
    };

    for (std::size_t i = 0; i < params.size(); ++i) {
        const auto& p = params[i];
        const int row = static_cast<int>(i);
        const float span = std::max(p.maximum - p.minimum, p.step);
        const int steps = std::clamp(static_cast<int>(std::llround(span / p.step)), 1, 2000);
        const float initial_clamped = std::clamp(
            overrides.count(p.name) ? overrides[p.name] : p.initial, p.minimum, p.maximum);

        grid->addWidget(new QLabel(QString::fromStdString(p.description), container), row, 0);

        auto* slider = new QSlider(Qt::Horizontal, container);
        slider->setRange(0, steps);
        slider->setValue(
            std::clamp(static_cast<int>(std::llround(((initial_clamped - p.minimum) / span) * steps)),
                       0, steps));
        grid->addWidget(slider, row, 1);

        auto* spin = new QDoubleSpinBox(container);
        spin->setRange(p.minimum, p.maximum);
        spin->setSingleStep(p.step);
        spin->setDecimals(p.step >= 1.0f ? 0 : (p.step >= 0.1f ? 1 : 3));
        spin->setValue(initial_clamped);
        grid->addWidget(spin, row, 2);

        bindings.push_back(RowBinding{p.name, p.initial, p.minimum, p.step, slider, spin});

        connect(slider, &QSlider::valueChanged, &dialog,
                [spin, p, span, steps, &serialize](int pos) {
                    const double val = std::clamp(
                        static_cast<double>(p.minimum) + (static_cast<double>(pos) / steps) * span,
                        static_cast<double>(p.minimum), static_cast<double>(p.maximum));
                    if (std::abs(spin->value() - val) > 1e-4) {
                        spin->blockSignals(true);
                        spin->setValue(val);
                        spin->blockSignals(false);
                    }
                    Settings::values.librashader_parameters.SetValue(serialize());
                });
        connect(spin, qOverload<double>(&QDoubleSpinBox::valueChanged), &dialog,
                [slider, p, span, steps, &serialize](double val) {
                    const int pos = std::clamp(
                        static_cast<int>(std::llround(((val - p.minimum) / span) * steps)), 0,
                        steps);
                    if (slider->value() != pos) {
                        slider->blockSignals(true);
                        slider->setValue(pos);
                        slider->blockSignals(false);
                    }
                    Settings::values.librashader_parameters.SetValue(serialize());
                });
    }

    scroll->setWidget(container);
    main_layout->addWidget(scroll);

    auto* buttons = new QDialogButtonBox(
        QDialogButtonBox::Ok | QDialogButtonBox::Cancel | QDialogButtonBox::RestoreDefaults,
        &dialog);
    connect(buttons->button(QDialogButtonBox::RestoreDefaults), &QPushButton::clicked, &dialog,
            [&]() {
                for (const auto& b : bindings) {
                    b.spin->setValue(b.initial);
                }
                Settings::values.librashader_parameters.SetValue(serialize());
            });
    connect(buttons, &QDialogButtonBox::accepted, &dialog, [&]() {
        pending_librashader_parameters = serialize();
        Settings::values.librashader_parameters.SetValue(pending_librashader_parameters);
        dialog.accept();
    });
    connect(buttons, &QDialogButtonBox::rejected, &dialog, [&]() {
        Settings::values.librashader_parameters.SetValue(pending_librashader_parameters);
        dialog.reject();
    });
    main_layout->addWidget(buttons);
    dialog.exec();
}

void ConfigureEnhancements::SetupPerGameUI() {
    // Block the global settings if a game is currently running that overrides them
    if (Settings::IsConfiguringGlobal()) {
        ui->widget_resolution->setEnabled(Settings::values.resolution_factor.UsingGlobal());
        ui->widget_antialiasing->setEnabled(Settings::values.antialiasing.UsingGlobal());
        ui->widget_texture_filter->setEnabled(Settings::values.texture_filter.UsingGlobal());
        ui->toggle_linear_filter->setEnabled(Settings::values.filter_mode.UsingGlobal());
        ui->use_integer_scaling->setEnabled(Settings::values.use_integer_scaling.UsingGlobal());
        ui->toggle_dump_textures->setEnabled(Settings::values.dump_textures.UsingGlobal());
        ui->toggle_custom_textures->setEnabled(Settings::values.custom_textures.UsingGlobal());
        ui->toggle_preload_textures->setEnabled(Settings::values.preload_textures.UsingGlobal());
        ui->toggle_async_custom_loading->setEnabled(
            Settings::values.async_custom_loading.UsingGlobal());
        ui->disable_right_eye_render->setEnabled(
            Settings::values.disable_right_eye_render.UsingGlobal());
        return;
    }

    ui->render_3d_combobox->setEnabled(false);
    ui->factor_3d->setEnabled(false);
    ui->mono_rendering_eye->setEnabled(false);

    ui->widget_shader->setVisible(false);
    ui->widget_retroarch_shader->setVisible(false);
    ui->fsr_group->setVisible(false);
    ui->vb_group->setVisible(false);

    ConfigurationShared::SetColoredTristate(ui->toggle_linear_filter, Settings::values.filter_mode,
                                            linear_filter);
    ConfigurationShared::SetColoredTristate(
        ui->use_integer_scaling, Settings::values.use_integer_scaling, use_integer_scaling);
    ConfigurationShared::SetColoredTristate(ui->toggle_dump_textures,
                                            Settings::values.dump_textures, dump_textures);
    ConfigurationShared::SetColoredTristate(ui->toggle_custom_textures,
                                            Settings::values.custom_textures, custom_textures);
    ConfigurationShared::SetColoredTristate(ui->toggle_preload_textures,
                                            Settings::values.preload_textures, preload_textures);
    ConfigurationShared::SetColoredTristate(ui->toggle_async_custom_loading,
                                            Settings::values.async_custom_loading,
                                            async_custom_loading);
    ConfigurationShared::SetColoredTristate(ui->disable_right_eye_render,
                                            Settings::values.disable_right_eye_render,
                                            disable_right_eye_render);

    ConfigurationShared::SetColoredComboBox(
        ui->resolution_factor_combobox, ui->widget_resolution,
        static_cast<int>(Settings::values.resolution_factor.GetValue(true)));

    ConfigurationShared::SetColoredComboBox(
        ui->antialiasing_combobox, ui->widget_antialiasing,
        static_cast<int>(Settings::values.antialiasing.GetValue(true)));

    ConfigurationShared::SetColoredComboBox(
        ui->texture_filter_combobox, ui->widget_texture_filter,
        static_cast<int>(Settings::values.texture_filter.GetValue(true)));
}
