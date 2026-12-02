// Copyright 2019-2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv2 or any later version
// Refer to the misc/licenses/gplv2.txt file included.

#include <QColorDialog>
#include <QFileDialog>
#include <QtGlobal>
#include "citra_qt/configuration/configuration_shared.h"
#include "citra_qt/configuration/configure_layout.h"
#include "citra_qt/configuration/configure_layout_cycle.h"
#include "citra_qt/storm_bezel_overlay.h"
#include "common/settings.h"
#include "ui_configure_layout.h"
#ifdef ENABLE_OPENGL
#include "video_core/renderer_opengl/post_processing_opengl.h"
#endif

ConfigureLayout::ConfigureLayout(QWidget* parent)
    : QWidget(parent), ui(std::make_unique<Ui::ConfigureLayout>()) {
    ui->setupUi(this);

    for (const auto& desc : StormBezel::GetStyleDescriptors()) {
        ui->bezel_style_combobox->addItem(QString::fromUtf8(desc.label),
                                          QString::fromLatin1(desc.key));
    }

    const auto update_bezel_controls = [this](bool enabled) {
        ui->bezel_style_combobox->setEnabled(enabled);
        ui->bezel_opacity_slider->setEnabled(enabled);
        const bool is_custom =
            enabled && ui->bezel_style_combobox->currentData().toString() ==
                           QStringLiteral("bezel_custom_png");
        ui->bezel_custom_path->setEnabled(enabled);
        ui->bezel_custom_browse_button->setEnabled(enabled);
        ui->bezel_custom_label->setEnabled(enabled || is_custom);
    };
    connect(ui->bezel_enabled_checkbox, &QCheckBox::toggled, this, update_bezel_controls);
    connect(ui->bezel_style_combobox,
            static_cast<void (QComboBox::*)(int)>(&QComboBox::currentIndexChanged), this,
            [this, update_bezel_controls](int) {
                update_bezel_controls(ui->bezel_enabled_checkbox->isChecked());
            });
    connect(ui->bezel_opacity_slider, &QSlider::valueChanged, this, [this](int val) {
        ui->bezel_opacity_value_label->setText(QStringLiteral("%1%").arg(val));
    });
    connect(ui->bezel_custom_browse_button, &QPushButton::clicked, this, [this] {
        const QString file = QFileDialog::getOpenFileName(
            this, tr("Select Custom PNG Bezel"), ui->bezel_custom_path->text(),
            tr("PNG Images (*.png);;All Files (*.*)"));
        if (!file.isEmpty()) {
            ui->bezel_custom_path->setText(file);
            const int custom_idx =
                ui->bezel_style_combobox->findData(QStringLiteral("bezel_custom_png"));
            if (custom_idx >= 0) {
                ui->bezel_style_combobox->setCurrentIndex(custom_idx);
            }
        }
    });

    SetupPerGameUI();
    SetConfiguration();
    update_bezel_controls(ui->bezel_enabled_checkbox->isChecked());

    ui->large_screen_proportion->setEnabled(
        (Settings::values.layout_option.GetValue() == Settings::LayoutOption::LargeScreen));
    connect(ui->layout_combobox,
            static_cast<void (QComboBox::*)(int)>(&QComboBox::currentIndexChanged), this,
            [this](int currentIndex) {
                ui->large_screen_proportion->setEnabled(
                    currentIndex == (uint)(Settings::LayoutOption::LargeScreen));
            });

    ui->small_screen_position_combobox->setEnabled(
        (Settings::values.layout_option.GetValue() == Settings::LayoutOption::LargeScreen));
    connect(ui->layout_combobox,
            static_cast<void (QComboBox::*)(int)>(&QComboBox::currentIndexChanged), this,
            [this](int currentIndex) {
                ui->small_screen_position_combobox->setEnabled(
                    currentIndex == (uint)(Settings::LayoutOption::LargeScreen));
            });

    ui->single_screen_layout_config_group->setEnabled(
        (Settings::values.layout_option.GetValue() == Settings::LayoutOption::SingleScreen) ||
        (Settings::values.layout_option.GetValue() == Settings::LayoutOption::SeparateWindows));
    connect(ui->layout_combobox,
            static_cast<void (QComboBox::*)(int)>(&QComboBox::currentIndexChanged), this,
            [this](int currentIndex) {
                ui->single_screen_layout_config_group->setEnabled(
                    (currentIndex == (uint)(Settings::LayoutOption::SingleScreen)) ||
                    (currentIndex == (uint)(Settings::LayoutOption::SeparateWindows)));
            });

    ui->custom_layout_group->setEnabled(
        (Settings::values.layout_option.GetValue() == Settings::LayoutOption::CustomLayout));
    connect(ui->layout_combobox,
            static_cast<void (QComboBox::*)(int)>(&QComboBox::currentIndexChanged), this,
            [this](int currentIndex) {
                ui->custom_layout_group->setEnabled(currentIndex ==
                                                    (uint)(Settings::LayoutOption::CustomLayout));
            });

    ui->screen_top_leftright_padding->setEnabled(Settings::values.screen_top_stretch.GetValue());

#if QT_VERSION < QT_VERSION_CHECK(6, 7, 0)
    connect(ui->screen_top_stretch, static_cast<void (QCheckBox::*)(int)>(&QCheckBox::stateChanged),
            this,
            [this](bool checkState) { ui->screen_top_leftright_padding->setEnabled(checkState); });
    ui->screen_top_topbottom_padding->setEnabled(Settings::values.screen_top_stretch.GetValue());
    connect(ui->screen_top_stretch, static_cast<void (QCheckBox::*)(int)>(&QCheckBox::stateChanged),
            this,
            [this](bool checkState) { ui->screen_top_topbottom_padding->setEnabled(checkState); });
    ui->screen_bottom_leftright_padding->setEnabled(
        Settings::values.screen_bottom_stretch.GetValue());
    connect(
        ui->screen_bottom_stretch, static_cast<void (QCheckBox::*)(int)>(&QCheckBox::stateChanged),
        this,
        [this](bool checkState) { ui->screen_bottom_leftright_padding->setEnabled(checkState); });
    ui->screen_bottom_topbottom_padding->setEnabled(
        Settings::values.screen_bottom_stretch.GetValue());
    connect(
        ui->screen_bottom_stretch, static_cast<void (QCheckBox::*)(int)>(&QCheckBox::stateChanged),
        this,
        [this](bool checkState) { ui->screen_bottom_topbottom_padding->setEnabled(checkState); });
#else
    connect(ui->screen_top_stretch, &QCheckBox::checkStateChanged, this,
            [this](bool checkState) { ui->screen_top_leftright_padding->setEnabled(checkState); });
    ui->screen_top_topbottom_padding->setEnabled(Settings::values.screen_top_stretch.GetValue());
    connect(ui->screen_top_stretch, &QCheckBox::checkStateChanged, this,
            [this](bool checkState) { ui->screen_top_topbottom_padding->setEnabled(checkState); });
    ui->screen_bottom_leftright_padding->setEnabled(
        Settings::values.screen_bottom_stretch.GetValue());
    connect(
        ui->screen_bottom_stretch, &QCheckBox::checkStateChanged, this,
        [this](bool checkState) { ui->screen_bottom_leftright_padding->setEnabled(checkState); });
    ui->screen_bottom_topbottom_padding->setEnabled(
        Settings::values.screen_bottom_stretch.GetValue());
    connect(
        ui->screen_bottom_stretch, &QCheckBox::checkStateChanged, this,
        [this](bool checkState) { ui->screen_bottom_topbottom_padding->setEnabled(checkState); });
#endif

    connect(ui->bg_button, &QPushButton::clicked, this, [this] {
        ui->bg_button->setEnabled(false);
        const QColor new_bg_color = QColorDialog::getColor(bg_color);
        if (!new_bg_color.isValid()) {
            ui->bg_button->setEnabled(true);
            return;
        }
        bg_color = new_bg_color;
        QPixmap pixmap(ui->bg_button->size());
        pixmap.fill(bg_color);
        const QIcon color_icon(pixmap);
        ui->bg_button->setIcon(color_icon);
        ui->bg_button->setEnabled(true);
    });

    connect(ui->customize_layouts_to_cycle, &QPushButton::clicked, this, [this] {
        ui->customize_layouts_to_cycle->setEnabled(false);
        QDialog* layout_cycle_dialog = new ConfigureLayoutCycle(this);
        layout_cycle_dialog->exec();
        ui->customize_layouts_to_cycle->setEnabled(true);
    });
}

ConfigureLayout::~ConfigureLayout() = default;

void ConfigureLayout::SetConfiguration() {

    if (!Settings::IsConfiguringGlobal()) {
        ConfigurationShared::SetPerGameSetting(ui->layout_combobox,
                                               &Settings::values.layout_option);
    } else {
        ui->layout_combobox->setCurrentIndex(
            static_cast<int>(Settings::values.layout_option.GetValue()));
    }

    ui->toggle_swap_screen->setChecked(Settings::values.swap_screen.GetValue());
    ui->toggle_upright_screen->setChecked(Settings::values.upright_screen.GetValue());
    ui->screen_gap->setValue(Settings::values.screen_gap.GetValue());
    ui->large_screen_proportion->setValue(Settings::values.large_screen_proportion.GetValue());
    ui->small_screen_position_combobox->setCurrentIndex(
        static_cast<int>(Settings::values.small_screen_position.GetValue()));
    ui->custom_top_x->setValue(Settings::values.custom_top_x.GetValue());
    ui->custom_top_y->setValue(Settings::values.custom_top_y.GetValue());
    ui->custom_top_width->setValue(Settings::values.custom_top_width.GetValue());
    ui->custom_top_height->setValue(Settings::values.custom_top_height.GetValue());
    ui->custom_bottom_x->setValue(Settings::values.custom_bottom_x.GetValue());
    ui->custom_bottom_y->setValue(Settings::values.custom_bottom_y.GetValue());
    ui->custom_bottom_width->setValue(Settings::values.custom_bottom_width.GetValue());
    ui->custom_bottom_height->setValue(Settings::values.custom_bottom_height.GetValue());
    ui->custom_second_layer_opacity->setValue(
        Settings::values.custom_second_layer_opacity.GetValue());

    ui->screen_top_stretch->setChecked(Settings::values.screen_top_stretch.GetValue());
    ui->screen_top_leftright_padding->setValue(
        Settings::values.screen_top_leftright_padding.GetValue());
    ui->screen_top_topbottom_padding->setValue(
        Settings::values.screen_top_topbottom_padding.GetValue());
    ui->screen_bottom_stretch->setChecked(Settings::values.screen_bottom_stretch.GetValue());
    ui->screen_bottom_leftright_padding->setValue(
        Settings::values.screen_bottom_leftright_padding.GetValue());
    ui->screen_bottom_topbottom_padding->setValue(
        Settings::values.screen_bottom_topbottom_padding.GetValue());
    bg_color =
        QColor::fromRgbF(Settings::values.bg_red.GetValue(), Settings::values.bg_green.GetValue(),
                         Settings::values.bg_blue.GetValue());
    QPixmap pixmap(ui->bg_button->size());
    pixmap.fill(bg_color);
    const QIcon color_icon(pixmap);
    ui->bg_button->setIcon(color_icon);

    const bool bezel_on = Settings::values.bezel_enabled.GetValue();
    ui->bezel_enabled_checkbox->setChecked(bezel_on);
    const QString saved_style = QString::fromStdString(Settings::values.bezel_style.GetValue());
    const int style_idx = ui->bezel_style_combobox->findData(saved_style);
    ui->bezel_style_combobox->setCurrentIndex(style_idx >= 0 ? style_idx : 0);
    const int bezel_opacity = std::clamp(Settings::values.bezel_opacity.GetValue(), 30, 100);
    ui->bezel_opacity_slider->setValue(bezel_opacity);
    ui->bezel_opacity_value_label->setText(QStringLiteral("%1%").arg(bezel_opacity));
    ui->bezel_custom_path->setText(
        QString::fromStdString(Settings::values.bezel_custom_path.GetValue()));
}

void ConfigureLayout::RetranslateUI() {
    ui->retranslateUi(this);
}

void ConfigureLayout::ApplyConfiguration() {
    Settings::values.large_screen_proportion = ui->large_screen_proportion->value();
    Settings::values.screen_gap = ui->screen_gap->value();
    Settings::values.small_screen_position = static_cast<Settings::SmallScreenPosition>(
        ui->small_screen_position_combobox->currentIndex());
    Settings::values.custom_top_x = ui->custom_top_x->value();
    Settings::values.custom_top_y = ui->custom_top_y->value();
    Settings::values.custom_top_width = ui->custom_top_width->value();
    Settings::values.custom_top_height = ui->custom_top_height->value();
    Settings::values.custom_bottom_x = ui->custom_bottom_x->value();
    Settings::values.custom_bottom_y = ui->custom_bottom_y->value();
    Settings::values.custom_bottom_width = ui->custom_bottom_width->value();
    Settings::values.custom_bottom_height = ui->custom_bottom_height->value();
    Settings::values.custom_second_layer_opacity = ui->custom_second_layer_opacity->value();

    Settings::values.screen_top_stretch = ui->screen_top_stretch->checkState();
    Settings::values.screen_top_leftright_padding = ui->screen_top_leftright_padding->value();
    Settings::values.screen_top_topbottom_padding = ui->screen_top_topbottom_padding->value();
    Settings::values.screen_bottom_stretch = ui->screen_bottom_stretch->checkState();
    Settings::values.screen_bottom_leftright_padding = ui->screen_bottom_leftright_padding->value();
    Settings::values.screen_bottom_topbottom_padding = ui->screen_bottom_topbottom_padding->value();

    ConfigurationShared::ApplyPerGameSetting(&Settings::values.layout_option, ui->layout_combobox);
    ConfigurationShared::ApplyPerGameSetting(&Settings::values.swap_screen, ui->toggle_swap_screen,
                                             swap_screen);
    ConfigurationShared::ApplyPerGameSetting(&Settings::values.upright_screen,
                                             ui->toggle_upright_screen, upright_screen);

    Settings::values.bg_red = static_cast<float>(bg_color.redF());
    Settings::values.bg_green = static_cast<float>(bg_color.greenF());
    Settings::values.bg_blue = static_cast<float>(bg_color.blueF());

    if (Settings::IsConfiguringGlobal()) {
        Settings::values.bezel_enabled = ui->bezel_enabled_checkbox->isChecked();
        const QString style_key = ui->bezel_style_combobox->currentData().toString();
        Settings::values.bezel_style =
            style_key.isEmpty() ? std::string("auto_system") : style_key.toStdString();
        Settings::values.bezel_opacity = std::clamp(ui->bezel_opacity_slider->value(), 30, 100);
        Settings::values.bezel_custom_path = ui->bezel_custom_path->text().trimmed().toStdString();
    }
}

void ConfigureLayout::SetupPerGameUI() {
    // Block the global settings if a game is currently running that overrides them
    if (Settings::IsConfiguringGlobal()) {
        ui->toggle_swap_screen->setEnabled(Settings::values.swap_screen.UsingGlobal());
        ui->toggle_upright_screen->setEnabled(Settings::values.upright_screen.UsingGlobal());
        return;
    }

    ui->bg_color_group->setVisible(false);
    ui->bezel_group->setVisible(false);

    ConfigurationShared::SetColoredTristate(ui->toggle_swap_screen, Settings::values.swap_screen,
                                            swap_screen);
    ConfigurationShared::SetColoredTristate(ui->toggle_upright_screen,
                                            Settings::values.upright_screen, upright_screen);

    ConfigurationShared::SetColoredComboBox(
        ui->layout_combobox, ui->widget_layout,
        static_cast<int>(Settings::values.layout_option.GetValue(true)));
}
