// Copyright 2026 STORM TEAM
// Licensed under GPLv2 or any later version
// Refer to the misc/licenses/gplv2.txt file included.

#pragma once

#include <atomic>
#include <memory>
#include <QDialog>
#include "citra_qt/update_checker.h"

class QLabel;
class QProgressBar;
class QPushButton;

class UpdateDialog : public QDialog {
    Q_OBJECT

public:
    explicit UpdateDialog(const QString& current_version, const UpdateChecker::ReleaseInfo& info,
                          QWidget* parent = nullptr);
    ~UpdateDialog() override;

private:
    void StartDownload(const QString& primary_url, const QString& primary_asset_name,
                       const QString& fallback_url, const QString& fallback_asset_name);

    QPushButton* download_btn = nullptr;
    QPushButton* cancel_download_btn = nullptr;
    QPushButton* bg_download_btn = nullptr;
    bool detach_to_background = false;
    QPushButton* remind_later_btn = nullptr;
    QPushButton* skip_version_btn = nullptr;
    QPushButton* gh_source_btn = nullptr;
    QPushButton* sgw_source_btn = nullptr;
    QProgressBar* download_progress = nullptr;
    QLabel* download_status_label = nullptr;
    bool has_gh_source = false;
    bool has_sgw_source = false;
    std::shared_ptr<std::atomic<bool>> cancel_flag;
};
