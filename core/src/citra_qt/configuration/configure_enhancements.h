// Copyright 2019-2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv2 or any later version
// Refer to the misc/licenses/gplv2.txt file included.

#pragma once

#include <memory>
#include <vector>
#include <QString>
#include <QWidget>
#include "common/common_types.h"

namespace Settings {
enum class StereoRenderOption : u32;
}

namespace ConfigurationShared {
enum class CheckState;
}

namespace Ui {
class ConfigureEnhancements;
}

class ConfigureEnhancements : public QWidget {
    Q_OBJECT

public:
    explicit ConfigureEnhancements(QWidget* parent = nullptr);
    ~ConfigureEnhancements();

    void ApplyConfiguration();
    void RetranslateUI();
    void SetConfiguration();

    void SetupPerGameUI();

private:
    void PopulateRender3dComboBox();
    void updateShaders(Settings::StereoRenderOption stereo_option);
    void updateTextureFilter(int index);
    void UpdateRetroArchStatusLabel();
    void OpenRetroArchParametersDialog();
    void LoadShaderCatalog();
    void PopulateShaderCategoryCombo();
    void PopulateShaderCatalogCombo();
    void UpdateShaderPreview();

    struct ShaderCatalogItem {
        QString id;
        QString name;
        QString group;
        QString preset_rel_path;
        QString resolved_file_path;
        QString ds_builtin;
        bool featured = false;
    };

    class ShaderPreviewCanvas;

    std::unique_ptr<Ui::ConfigureEnhancements> ui;
    std::vector<ShaderCatalogItem> shader_catalog_items;
    ShaderPreviewCanvas* shader_preview_canvas = nullptr;
    std::string pending_librashader_parameters;
    ConfigurationShared::CheckState linear_filter;
    ConfigurationShared::CheckState use_integer_scaling;
    ConfigurationShared::CheckState dump_textures;
    ConfigurationShared::CheckState custom_textures;
    ConfigurationShared::CheckState preload_textures;
    ConfigurationShared::CheckState async_custom_loading;
    ConfigurationShared::CheckState disable_right_eye_render;
    QColor bg_color;
};
