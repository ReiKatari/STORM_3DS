// Copyright 2026 STORM TEAM
// Licensed under GPLv2 or any later version
// Refer to the misc/licenses/gplv2.txt file included.

#pragma once

#include <atomic>
#include <cstdint>
#include <map>
#include <memory>
#include <string>
#include <vector>
#include <QDialog>
#include <QPixmap>

class QLabel;
class QLineEdit;
class QProgressBar;
class QPushButton;
class QTabBar;
class QTableWidget;

struct SgwQtStoreItem {
    std::string key;
    int game_id = 0;
    int translation_release_id = 0;
    std::string title;
    std::string raw_title;
    std::string platform_name;
    bool is_new_3ds = false;
    std::string regions;
    std::string catalog_version;
    std::string translation_version;
    int translation_build = 0;
    std::string effective_version;
    std::string code_name;
    std::string serial_id;
    std::string size_label;
    std::string cover_url;
    std::string translation_author;
    std::string translation_type;
    std::string translation_progress;
    std::string translation_url;
    std::string translation_file_name;
    bool has_catalog_file = false;
    bool has_rus = false;
    bool has_ra = false;
    bool is_storm_team = false;
    bool is_recommended = false;
    int downloads = 0;

    // Local library matching state
    std::string matched_local_path;
    std::string matched_local_version;
    bool is_installed = false;
    bool update_available = false;
    std::string update_label;
};

class SgwStoreDialog : public QDialog {
    Q_OBJECT

public:
    explicit SgwStoreDialog(QWidget* parent = nullptr);
    ~SgwStoreDialog() override;

signals:
    void LibraryChanged();

private slots:
    void OnSearchOrFilterChanged();
    void OnTabChanged(int index);
    void OnRefreshClicked();
    void OnActionClicked();
    void OnCancelClicked();
    void OnSelectionChanged();

private:
    void ApplyThemeStyling();
    void StartCatalogLoad();
    void PopulateTable();
    void StartVisibleCoversLoad();
    void UpdateActionButtonState();
    QString FormatTranslationType(const std::string& raw) const;
    std::string ResolveTargetDirectory(const SgwQtStoreItem& item);

    QLineEdit* search_edit = nullptr;
    QTabBar* tab_bar = nullptr;
    QPushButton* refresh_btn = nullptr;
    QTableWidget* table = nullptr;
    QLabel* status_label = nullptr;
    QProgressBar* progress_bar = nullptr;
    QPushButton* action_btn = nullptr;
    QPushButton* cancel_btn = nullptr;

    std::vector<SgwQtStoreItem> all_items;
    std::vector<int> visible_indices;
    std::map<std::string, QPixmap> cover_pixmap_cache;

    bool user_selected_tab = false;
    bool updating_tabs = false;

    std::shared_ptr<std::atomic<bool>> dialog_closed = std::make_shared<std::atomic<bool>>(false);
    std::shared_ptr<std::atomic<bool>> download_cancelled = std::make_shared<std::atomic<bool>>(false);
    std::shared_ptr<std::atomic<std::uint64_t>> cover_generation = std::make_shared<std::atomic<std::uint64_t>>(0);
    std::atomic<bool> is_downloading{false};
};
