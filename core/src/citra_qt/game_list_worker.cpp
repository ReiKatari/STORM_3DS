// Copyright 2018-2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

// Copyright 2018 yuzu emulator team
// Licensed under GPLv2 or any later version
// Refer to the misc/licenses/gplv2.txt file included.

#include <memory>
#include <string>
#include <utility>
#include <vector>
#include <QDir>
#include <QFile>
#include <QFileInfo>
#include <QIcon>
#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonObject>
#include "citra_qt/compatibility_list.h"
#include "citra_qt/game_list.h"
#include "citra_qt/game_list_p.h"
#include "citra_qt/game_list_worker.h"
#include "citra_qt/uisettings.h"
#include "common/common_paths.h"
#include "common/file_util.h"
#include "core/hle/service/am/am.h"
#include "core/hle/service/fs/archive.h"
#include "core/loader/loader.h"
#include "virtualboy/vb_rom_info.h"

namespace {
bool HasSupportedFileExtension(const std::string& file_name) {
    const QFileInfo file = QFileInfo(QString::fromStdString(file_name));
    return GameList::supported_file_extensions.contains(file.suffix(), Qt::CaseInsensitive);
}
} // Anonymous namespace

GameListWorker::GameListWorker(QVector<UISettings::GameDir>& game_dirs,
                               const CompatibilityList& compatibility_list,
                               const PlayTime::PlayTimeManager& play_time_manager_)
    : game_dirs(game_dirs), compatibility_list(compatibility_list),
      play_time_manager{play_time_manager_} {}

GameListWorker::~GameListWorker() = default;

void GameListWorker::AddFstEntriesToGameList(const std::string& dir_path, unsigned int recursion,
                                             GameListDir* parent_dir,
                                             Service::FS::MediaType media_type) {
    const auto callback = [this, recursion, parent_dir,
                           media_type](u64* num_entries_out, const std::string& directory,
                                       const std::string& virtual_name) -> bool {
        if (stop_processing) {
            // Breaks the callback loop.
            return false;
        }

        const std::string physical_name = directory + DIR_SEP + virtual_name;
        const bool is_dir = FileUtil::IsDirectory(physical_name);
        if (!is_dir && HasSupportedFileExtension(physical_name)) {
            if (StormVB::IsVirtualBoyFile(physical_name)) {
                const auto vb_info = StormVB::ParseVirtualBoyRomFile(physical_name);
                if (!vb_info.valid) {
                    return true;
                }
                const u64 vb_program_id = 0x5642000000000000ULL | static_cast<u64>(vb_info.crc32);
                const int target_icon_size =
                    IconSizes.at(UISettings::values.game_list_icon_size.GetValue());
                QPixmap vb_icon;
                if (target_icon_size > 0) {
                    const auto icon_bytes = StormVB::BuildVirtualBoyIconRgb565(target_icon_size);
                    QImage img(icon_bytes.data(), target_icon_size, target_icon_size,
                               QImage::Format::Format_RGB16);
                    vb_icon = QPixmap::fromImage(img.copy());
                }
                QString vb_region = QCoreApplication::translate("GameRegion", "Region free");
                if (vb_info.region_code == "USA") {
                    vb_region = QCoreApplication::translate("GameRegion", "North America");
                } else if (vb_info.region_code == "JPN") {
                    vb_region = QCoreApplication::translate("GameRegion", "Japan");
                } else if (vb_info.region_code == "EUR") {
                    vb_region = QCoreApplication::translate("GameRegion", "Europe");
                }
                const QString vb_title = QString::fromStdString(vb_info.title);
                auto* vb_item = new GameListItemPath(QString::fromStdString(physical_name), vb_icon,
                                                     vb_title, vb_title, vb_program_id, media_type);
                vb_item->setData(QStringLiteral("virtual_boy"), GameListItemPath::PlatformRole);
                emit EntryReady(
                    {
                        vb_item,
                        new GameListItemCompat(QStringLiteral("0")),
                        new GameListItemRegion(vb_region),
                        new GameListItem(QStringLiteral("Nintendo Virtual Boy")),
                        new GameListItemSize(FileUtil::GetSize(physical_name)),
                        new GameListItemPlayTime(play_time_manager.GetPlayTime(vb_program_id)),
                    },
                    parent_dir);
                return true;
            }
            const QString ext_lower = QFileInfo(QString::fromStdString(physical_name)).suffix().toLower();
            if (ext_lower == QStringLiteral("zip") || ext_lower == QStringLiteral("7z") ||
                ext_lower == QStringLiteral("rar") || ext_lower == QStringLiteral("cia") ||
                ext_lower == QStringLiteral("zcia") || ext_lower == QStringLiteral("bcia") ||
                ext_lower == QStringLiteral("artic")) {
                // Allow Loader::GetLoader & STORM archive scanner to inspect 3DS / CIA / compressed entries
            }

            std::unique_ptr<Loader::AppLoader> loader = Loader::GetLoader(physical_name);
            if (!loader) {
                return true;
            }

            bool executable = false;
            const auto res = loader->IsExecutable(executable);
            if (!executable && res != Loader::ResultStatus::ErrorEncrypted) {
                return true;
            }

            u64 program_id = 0;
            loader->ReadProgramId(program_id);

            u64 extdata_id = 0;
            loader->ReadExtdataId(extdata_id);

            std::vector<u8> smdh;
            loader->ReadIcon(smdh, true);

            const auto system_title = ((program_id >> 32) & 0xFFFFFFFF) == 0x00040010;
            if (Loader::IsValidSMDH(smdh)) {
                if (system_title) {
                    auto smdh_struct = reinterpret_cast<Loader::SMDH*>(smdh.data());
                    if (!smdh_struct->flags.visible) {
                        // Skip system titles without the visible flag.
                        return true;
                    }
                }
            } else if (UISettings::values.game_list_hide_no_icon || system_title) {
                // Skip this invalid entry
                return true;
            }

            auto it = FindMatchingCompatibilityEntry(compatibility_list, program_id);

            // The game list uses this as compatibility number for untested games
            QString compatibility(QStringLiteral("99"));
            if (it != compatibility_list.end())
                compatibility = it->second.first;

            auto* item_path = new GameListItemPath(
                QString::fromStdString(physical_name), smdh, program_id, extdata_id, media_type,
                res == Loader::ResultStatus::ErrorEncrypted,
                loader->GetFileType() == Loader::FileType::CCI);
            const std::string lower_fn = QFileInfo(QString::fromStdString(physical_name)).fileName().toLower().toStdString();
            if (lower_fn.find("new 3ds") != std::string::npos || lower_fn.find("new3ds") != std::string::npos ||
                lower_fn.find("n3ds") != std::string::npos) {
                item_path->setData(QStringLiteral("new_3ds"), GameListItemPath::PlatformRole);
            } else {
                item_path->setData(QStringLiteral("3ds"), GameListItemPath::PlatformRole);
            }
            emit EntryReady(
                {
                    item_path,
                    new GameListItemCompat(compatibility),
                    new GameListItemRegion(smdh),
                    new GameListItem(QString::fromStdString(
                        Loader::GetFileTypeString(loader->GetFileType(), loader->IsFileCompressed(),
                                                  loader->IsFileBundle()))),
                    new GameListItemSize(FileUtil::GetSize(physical_name)),
                    new GameListItemPlayTime(play_time_manager.GetPlayTime(program_id)),
                },
                parent_dir);

        } else if (is_dir && recursion > 0) {
            watch_list.append(QString::fromStdString(physical_name));
            AddFstEntriesToGameList(physical_name, recursion - 1, parent_dir, media_type);
        }

        return true;
    };

    FileUtil::ForeachDirectoryEntry(nullptr, dir_path, callback);
}

void GameListWorker::run() {
    stop_processing = false;
    for (UISettings::GameDir& game_dir : game_dirs) {
        if (game_dir.path == QStringLiteral("INSTALLED")) {
            QString games_path =
                QString::fromStdString(FileUtil::GetUserPath(FileUtil::UserPath::SDMCDir)) +
                QStringLiteral("Nintendo "
                               "3DS/00000000000000000000000000000000/"
                               "00000000000000000000000000000000/title/00040000");
            QString demos_path =
                QString::fromStdString(FileUtil::GetUserPath(FileUtil::UserPath::SDMCDir)) +
                QStringLiteral(
                    "Nintendo "
                    "3DS/00000000000000000000000000000000/00000000000000000000000000000000/title/"
                    "00040002");
            watch_list.append(games_path);
            watch_list.append(demos_path);
            auto* const game_list_dir = new GameListDir(game_dir, GameListItemType::InstalledDir);
            emit DirEntryReady(game_list_dir);
            AddFstEntriesToGameList(games_path.toStdString(), 2, game_list_dir,
                                    Service::FS::MediaType::SDMC);
            AddFstEntriesToGameList(demos_path.toStdString(), 2, game_list_dir,
                                    Service::FS::MediaType::SDMC);
        } else if (game_dir.path == QStringLiteral("SYSTEM")) {
            QString path =
                QString::fromStdString(FileUtil::GetUserPath(FileUtil::UserPath::NANDDir)) +
                QStringLiteral("00000000000000000000000000000000/title/00040010");
            watch_list.append(path);
            auto* const game_list_dir = new GameListDir(game_dir, GameListItemType::SystemDir);
            emit DirEntryReady(game_list_dir);
            AddFstEntriesToGameList(path.toStdString(), 2, game_list_dir,
                                    Service::FS::MediaType::NAND);
        } else {
            watch_list.append(game_dir.path);
            auto* const game_list_dir = new GameListDir(game_dir);
            emit DirEntryReady(game_list_dir);
            AddFstEntriesToGameList(game_dir.path.toStdString(), game_dir.deep_scan ? 256 : 0,
                                    game_list_dir, Service::FS::MediaType::GameCard);
        }
    }

    if (!stop_processing && UISettings::values.sgw_direct_play_enabled.GetValue()) {
        const QString cache_path = QString::fromStdString(
            FileUtil::GetUserPath(FileUtil::UserPath::ConfigDir) + "sgw_catalog_cache.json");
        QFile cache_file(cache_path);
        if (cache_file.open(QIODevice::ReadOnly)) {
            const QJsonDocument doc = QJsonDocument::fromJson(cache_file.readAll());
            if (doc.isArray() && !doc.array().isEmpty()) {
                UISettings::GameDir cloud_dir{QStringLiteral("SGW_CLOUD"), false, true};
                auto* const cloud_dir_item = new GameListDir(cloud_dir, GameListItemType::SgwCloudDir);
                cloud_dir_item->setData(-1, GameListDir::GameDirRole);
                emit DirEntryReady(cloud_dir_item);

                const int icon_size =
                    IconSizes.at(UISettings::values.game_list_icon_size.GetValue());
                const QPixmap icon_3ds =
                    icon_size > 0 ? QIcon(QStringLiteral(":/storm_plat_icons/ic_plat_3ds.png")).pixmap(icon_size)
                                  : QPixmap();
                const QPixmap icon_n3ds =
                    icon_size > 0 ? QIcon(QStringLiteral(":/storm_plat_icons/ic_plat_new_3ds.png")).pixmap(icon_size)
                                  : QPixmap();
                const QPixmap icon_vb =
                    icon_size > 0 ? QIcon(QStringLiteral(":/storm_plat_icons/ic_plat_virtual_boy.png")).pixmap(icon_size)
                                  : QPixmap();

                for (const QJsonValue& val : doc.array()) {
                    if (stop_processing) break;
                    if (!val.isObject()) continue;
                    const QJsonObject obj = val.toObject();
                    const int game_id = obj.value(QStringLiteral("game_id")).toInt();
                    const QString title = obj.value(QStringLiteral("title")).toString();
                    if (game_id <= 0 || title.isEmpty()) continue;

                    const QString plat_raw = obj.value(QStringLiteral("platform_name")).toString().toLower();
                    const bool is_vb = plat_raw.contains(QStringLiteral("virtual boy"));
                    const bool is_n3ds = !is_vb && (obj.value(QStringLiteral("is_new_3ds")).toBool() ||
                                                    plat_raw.contains(QStringLiteral("new")));
                    const QString plat_id = is_vb ? QStringLiteral("virtual_boy")
                                                  : (is_n3ds ? QStringLiteral("new_3ds") : QStringLiteral("3ds"));
                    const QPixmap& plat_icon = is_vb ? icon_vb : (is_n3ds ? icon_n3ds : icon_3ds);
                    const QString regions = obj.value(QStringLiteral("regions")).toString();
                    const QString size_lbl = obj.value(QStringLiteral("size_label")).toString();

                    const QString sgw_uri = QStringLiteral("sgw://%1|%2|%3")
                                                .arg(game_id)
                                                .arg(title)
                                                .arg(is_vb ? 1 : 0);
                    const u64 pseudo_id = 0x5347570000000000ULL | static_cast<u64>(static_cast<u32>(game_id));
                    auto* cloud_item = new GameListItemPath(
                        sgw_uri, plat_icon, title, title, pseudo_id, Service::FS::MediaType::GameCard);
                    cloud_item->setData(plat_id, GameListItemPath::PlatformRole);
                    cloud_item->setData(true, GameListItemPath::IsCloudSgwRole);

                    emit EntryReady(
                        {
                            cloud_item,
                            new GameListItemCompat(QStringLiteral("0")),
                            new GameListItemRegion(regions.isEmpty() ? QStringLiteral("Cloud") : regions),
                            new GameListItem(QStringLiteral("SGW Cloud")),
                            new GameListItem(size_lbl.isEmpty() ? QStringLiteral("Cloud") : size_lbl),
                            new GameListItemPlayTime(play_time_manager.GetPlayTime(pseudo_id)),
                        },
                        cloud_dir_item);
                }
            }
        }
    }

    emit Finished(watch_list);
}

void GameListWorker::Cancel() {
    this->disconnect();
    stop_processing = true;
}
