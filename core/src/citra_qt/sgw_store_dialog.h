// Copyright 2026 STORM TEAM
// Licensed under GPLv2 or any later version
// Refer to the misc/licenses/gplv2.txt file included.

#pragma once

#include <atomic>
#include <cstdint>
#include <map>
#include <memory>
#include <optional>
#include <string>
#include <vector>
#include <QDialog>
#include <QPixmap>

class QComboBox;
class QFormLayout;
class QFrame;
class QLabel;
class QLineEdit;
class QListWidget;
class QProgressBar;
class QPushButton;
class QSplitter;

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
    std::string developer;
    std::string publisher;
    std::string franchise;
    std::string release_date;
    std::string genres;
    std::string players_count;
    std::string description;
    std::string text_langs;
    std::string voice_langs;
    std::string updated_at;
    double average_rating = 0.0;
    std::string translation_author;
    std::string translation_type;
    std::string translation_progress;
    int translation_progress_pct = -1;
    std::string translation_notes;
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
    void PopulateCatalogList();
    void StartVisibleCoversLoad();
    void UpdateDetailPane();
    void UpdateActionButtonState();
    QString FormatTranslationType(const std::string& raw) const;
    std::string ResolveTargetDirectory(const SgwQtStoreItem& item);

    QLabel* header_count_label = nullptr;
    QLineEdit* search_edit = nullptr;
    QComboBox* filter_combo = nullptr;
    QComboBox* region_combo = nullptr;
    QComboBox* platform_combo = nullptr;
    QPushButton* refresh_btn = nullptr;
    QSplitter* main_splitter = nullptr;
    QListWidget* list_widget = nullptr;

    QLabel* detail_cover_label = nullptr;
    QLabel* detail_title_label = nullptr;
    QLabel* detail_badges_label = nullptr;
    QFormLayout* detail_meta_form = nullptr;
    QFrame* detail_trans_frame = nullptr;
    QFormLayout* detail_trans_form = nullptr;
    QProgressBar* detail_trans_progress = nullptr;
    QLabel* detail_notes_label = nullptr;
    QFrame* detail_desc_frame = nullptr;
    QLabel* detail_desc_label = nullptr;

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

namespace SgwDirectPlay {
std::optional<std::string> StreamGameToCache(int game_id, const std::string& title_hint,
                                             bool is_vb, std::string& out_error);
} // namespace SgwDirectPlay
