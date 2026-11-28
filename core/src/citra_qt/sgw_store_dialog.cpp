// Copyright 2026 STORM TEAM
// Licensed under GPLv2 or any later version
// Refer to the misc/licenses/gplv2.txt file included.

#include <algorithm>
#include <array>
#include <cctype>
#include <chrono>
#include <filesystem>
#include <fstream>
#include <functional>
#include <map>
#include <optional>
#include <set>
#include <sstream>
#include <string>
#include <thread>
#include <vector>

#ifdef _WIN32
#include <windows.h>
#include <winhttp.h>
#endif

#include <QAbstractItemView>
#include <QComboBox>
#include <QDir>
#include <QFileDialog>
#include <QFileInfo>
#include <QFrame>
#include <QHBoxLayout>
#include <QHeaderView>
#include <QLabel>
#include <QLineEdit>
#include <QMessageBox>
#include <QMetaObject>
#include <QPointer>
#include <QProcess>
#include <QProgressBar>
#include <QPushButton>
#include <QRegularExpression>
#include <QTableWidget>
#include <QTableWidgetItem>
#include <QUrl>
#include <QVBoxLayout>
#include <json.hpp>

#include "citra_qt/sgw_store_dialog.h"
#include "citra_qt/storm_theme.h"
#include "citra_qt/uisettings.h"
#include "common/common_paths.h"
#include "common/file_util.h"
#include "common/logging/log.h"

namespace {

std::string PathToUtf8(const std::filesystem::path& p) {
    return QString::fromStdWString(p.wstring()).toStdString();
}

std::filesystem::path Utf8ToPath(const std::string& s) {
    return std::filesystem::path(QString::fromUtf8(s.c_str()).toStdWString());
}

constexpr std::array<const char*, 2> SGW_HOSTS = {
    "stormgamesworld.ru",
    "storm-games.world",
};

constexpr std::array<const char*, 6> PLAYABLE_EXTS = {
    ".cci", ".3ds", ".zcci", ".z3ds", ".cxi", ".cia",
};

std::string ToLowerAscii(std::string s) {
    for (char& c : s) {
        c = static_cast<char>(std::tolower(static_cast<unsigned char>(c)));
    }
    return s;
}

std::string TrimAscii(const std::string& s) {
    std::size_t start = 0;
    while (start < s.size() && std::isspace(static_cast<unsigned char>(s[start]))) {
        ++start;
    }
    std::size_t end = s.size();
    while (end > start && std::isspace(static_cast<unsigned char>(s[end - 1]))) {
        --end;
    }
    return s.substr(start, end - start);
}

std::string CleanVersion(std::string v) {
    v = TrimAscii(v);
    if (v.size() >= 2 && (v[0] == 'v' || v[0] == 'V') && v[1] == '.') {
        v.erase(0, 2);
    } else if (!v.empty() && (v[0] == 'v' || v[0] == 'V')) {
        v.erase(0, 1);
    }
    return TrimAscii(v);
}

std::string SafeJsonString(const nlohmann::json& obj, const char* key) {
    if (!obj.is_object() || !obj.contains(key) || obj[key].is_null() || !obj[key].is_string()) {
        return {};
    }
    std::string val = TrimAscii(obj[key].get<std::string>());
    if (ToLowerAscii(val) == "null" || val == "-") {
        return {};
    }
    return val;
}

std::string ExtractRegionsString(const nlohmann::json& obj, const std::string& final_title) {
    std::vector<std::string> regs;
    if (obj.is_object() && obj.contains("regions") && obj["regions"].is_array()) {
        for (const auto& item : obj["regions"]) {
            if (item.is_string()) {
                const std::string r = TrimAscii(item.get<std::string>());
                if (!r.empty() && ToLowerAscii(r) != "null") {
                    regs.push_back(r);
                }
            }
        }
    }
    if (regs.empty() && !final_title.empty()) {
        static const QRegularExpression rx(QStringLiteral("\\[(EU|EUR|US|USA|JP|JPN|WW|AU|KR|TW|RU|RUS)\\]"),
                                           QRegularExpression::CaseInsensitiveOption);
        auto it = rx.globalMatch(QString::fromUtf8(final_title.c_str()));
        while (it.hasNext()) {
            const QString tag = it.next().captured(1).toUpper();
            const std::string s = tag.toStdString();
            if (std::find(regs.begin(), regs.end(), s) == regs.end()) {
                regs.push_back(s);
            }
        }
    }
    std::string joined;
    for (std::size_t i = 0; i < regs.size(); ++i) {
        if (i > 0) {
            joined += ", ";
        }
        joined += regs[i];
    }
    return joined;
}

std::string ExtractCodeNameString(const nlohmann::json& obj, const std::string& final_title) {
    const std::string direct = SafeJsonString(obj, "codeName");
    if (!direct.empty()) {
        return direct;
    }
    if (!final_title.empty()) {
        static const QRegularExpression rx(QStringLiteral("\\b((?:CTR|KTR)-[A-Z0-9]{1,2}-[A-Z0-9]{3,5})\\b"),
                                           QRegularExpression::CaseInsensitiveOption);
        const auto m = rx.match(QString::fromUtf8(final_title.c_str()));
        if (m.hasMatch()) {
            return m.captured(1).toUpper().toStdString();
        }
    }
    return {};
}

std::string ExtractSerialIdString(const nlohmann::json& obj, const std::string& final_title) {
    const std::string direct = SafeJsonString(obj, "serialId");
    if (!direct.empty()) {
        return direct;
    }
    if (!final_title.empty()) {
        static const QRegularExpression hex_rx(QStringLiteral("\\b(0004[0-9A-Fa-f]{12})\\b"));
        const auto mh = hex_rx.match(QString::fromUtf8(final_title.c_str()));
        if (mh.hasMatch()) {
            return mh.captured(1).toUpper().toStdString();
        }
        static const QRegularExpression ser_rx(QStringLiteral("\\b((?:CTR|KTR)-[A-Z0-9]{1,2}-[A-Z0-9]{3,5})\\b"),
                                               QRegularExpression::CaseInsensitiveOption);
        const auto ms = ser_rx.match(QString::fromUtf8(final_title.c_str()));
        if (ms.hasMatch()) {
            return ms.captured(1).toUpper().toStdString();
        }
    }
    return {};
}

struct ParsedModInfo {
    std::string translator;
    std::string translation_version;
    bool is_storm_team = false;
    bool has_rus_mod = false;
};

ParsedModInfo ParseModsTranslationInfo(const nlohmann::json& mods_json) {
    ParsedModInfo out;
    if (!mods_json.is_array() || mods_json.empty()) {
        return out;
    }
    QString chosen_desc;
    for (const auto& m : mods_json) {
        if (!m.is_object()) {
            continue;
        }
        const QString name = QString::fromUtf8(SafeJsonString(m, "name").c_str());
        const QString desc = QString::fromUtf8(SafeJsonString(m, "description").c_str());
        if (name.contains(QStringLiteral("RUS"), Qt::CaseInsensitive) ||
            desc.contains(QStringLiteral("STORM"), Qt::CaseInsensitive)) {
            out.has_rus_mod = true;
        }
        if (desc.isEmpty()) {
            continue;
        }
        const bool priority = desc.contains(QStringLiteral("Перевод"), Qt::CaseInsensitive) ||
                              desc.contains(QStringLiteral("STORM"), Qt::CaseInsensitive) ||
                              name.contains(QStringLiteral("RUS"), Qt::CaseInsensitive) ||
                              name.contains(QStringLiteral("MOD"), Qt::CaseInsensitive);
        if (chosen_desc.isEmpty() || priority) {
            chosen_desc = desc;
            if (desc.contains(QStringLiteral("STORM"), Qt::CaseInsensitive)) {
                break;
            }
        }
    }
    if (chosen_desc.isEmpty()) {
        return out;
    }

    QString norm = chosen_desc.trimmed();
    static const QRegularExpression prefix_rx(
        QStringLiteral("^(?:перевод|локализация|русификатор)\\s*:\\s*"),
        QRegularExpression::CaseInsensitiveOption);
    norm.remove(prefix_rx);
    norm = norm.trimmed();

    static const QRegularExpression dash_rx(QStringLiteral("\\s*[-\\x{2013}\\x{2014}]\\s*"));
    static const QRegularExpression date_rx(QStringLiteral("^\\d{1,2}\\.\\d{1,2}\\.\\d{2,4}$"));
    const auto dm = dash_rx.match(norm);
    QString translator;
    QString tr_ver;

    if (dm.hasMatch()) {
        translator = norm.left(dm.capturedStart()).trimmed();
        const QString after_dash = norm.mid(dm.capturedEnd()).trimmed();
        const int open_p = after_dash.indexOf(QLatin1Char('('));
        const QString before_paren = (open_p >= 0 ? after_dash.left(open_p) : after_dash).trimmed();
        const int close_p = open_p >= 0 ? after_dash.indexOf(QLatin1Char(')'), open_p + 1) : -1;
        const QString in_paren = (open_p >= 0 && close_p > open_p)
                                     ? after_dash.mid(open_p + 1, close_p - open_p - 1).trimmed()
                                     : QString();
        auto has_digit = [](const QString& q) {
            for (const QChar c : q) {
                if (c.isDigit()) return true;
            }
            return false;
        };
        if (date_rx.match(before_paren).hasMatch() && has_digit(in_paren)) {
            tr_ver = QString::fromUtf8(CleanVersion(in_paren.toStdString()).c_str());
        } else if (!before_paren.isEmpty() && !date_rx.match(before_paren).hasMatch()) {
            tr_ver = QString::fromUtf8(CleanVersion(before_paren.toStdString()).c_str());
        } else if (has_digit(in_paren)) {
            tr_ver = QString::fromUtf8(CleanVersion(in_paren.toStdString()).c_str());
        }
    } else {
        const int open_p = norm.indexOf(QLatin1Char('('));
        if (open_p > 0) {
            translator = norm.left(open_p).trimmed();
            const int close_p = norm.indexOf(QLatin1Char(')'), open_p + 1);
            const QString in_paren = (close_p > open_p) ? norm.mid(open_p + 1, close_p - open_p - 1).trimmed() : QString();
            for (const QChar c : in_paren) {
                if (c.isDigit()) {
                    tr_ver = QString::fromUtf8(CleanVersion(in_paren.toStdString()).c_str());
                    break;
                }
            }
        } else {
            translator = norm;
        }
    }

    out.translator = translator.toStdString();
    out.translation_version = tr_ver.toStdString();
    out.is_storm_team = translator.contains(QStringLiteral("STORM TEAM"), Qt::CaseInsensitive) ||
                        chosen_desc.contains(QStringLiteral("STORM TEAM"), Qt::CaseInsensitive);
    if (!out.translator.empty()) {
        out.has_rus_mod = true;
    }
    return out;
}

std::string FormatTrType(const std::string& raw) {
    const std::string up = ToLowerAscii(TrimAscii(raw));
    if (up == "text_and_textures" || up == "text_textures") return "Текст и текстуры";
    if (up == "full") return "Полный перевод";
    if (up == "text") return "Текст";
    if (up == "voice") return "Озвучка";
    return TrimAscii(raw);
}

bool Is3dsPlatformName(const std::string& platform) {
    const std::string lower = ToLowerAscii(TrimAscii(platform));
    return (lower == "nintendo 3ds" || lower == "new nintendo 3ds" ||
            (lower.find("3ds") != std::string::npos && lower.find("android") == std::string::npos));
}

std::string NormalizeTitleForMatch(std::string raw) {
    // Strip extension
    const auto dot = raw.find_last_of('.');
    if (dot != std::string::npos) {
        const std::string ext = ToLowerAscii(raw.substr(dot));
        for (const char* p_ext : PLAYABLE_EXTS) {
            if (ext == p_ext || ext == ".zip" || ext == ".7z") {
                raw.erase(dot);
                break;
            }
        }
    }
    // Remove bracketed/parenthesized tags
    std::string stripped;
    int depth_paren = 0;
    int depth_brack = 0;
    for (char ch : raw) {
        if (ch == '(') {
            ++depth_paren;
            stripped.push_back(' ');
        } else if (ch == ')' && depth_paren > 0) {
            --depth_paren;
            stripped.push_back(' ');
        } else if (ch == '[') {
            ++depth_brack;
            stripped.push_back(' ');
        } else if (ch == ']' && depth_brack > 0) {
            --depth_brack;
            stripped.push_back(' ');
        } else if (depth_paren == 0 && depth_brack == 0) {
            stripped.push_back(ch);
        }
    }
    std::string out;
    bool prev_space = true;
    for (unsigned char uc : stripped) {
        if (std::isalnum(uc) || uc >= 0x80) {
            out.push_back(uc < 0x80 ? static_cast<char>(std::tolower(uc)) : static_cast<char>(uc));
            prev_space = false;
        } else if (uc == '&') {
            out += " and ";
            prev_space = true;
        } else if (!prev_space) {
            out.push_back(' ');
            prev_space = true;
        }
    }
    out = TrimAscii(out);
    if (out.rfind("the ", 0) == 0 && out.size() > 6) {
        out = out.substr(4);
    }
    return out;
}

bool HasRusHint(const std::string& filename) {
    const std::string lower = ToLowerAscii(filename);
    return lower.find("[rus]") != std::string::npos || lower.find("(rus)") != std::string::npos ||
           lower.find(" rus") != std::string::npos || lower.find("storm team") != std::string::npos;
}

std::string ExtractVersionFromName(const std::string& filename) {
    const std::string lower = ToLowerAscii(filename);
    auto extract_after = [&](const std::string& key) -> std::string {
        const auto pos = lower.find(key);
        if (pos == std::string::npos) {
            return {};
        }
        std::size_t idx = pos + key.size();
        while (idx < lower.size() && (lower[idx] == ' ' || lower[idx] == '.')) {
            ++idx;
        }
        std::string res;
        while (idx < lower.size() &&
               (std::isdigit(static_cast<unsigned char>(lower[idx])) || lower[idx] == '.' ||
                std::isalpha(static_cast<unsigned char>(lower[idx])))) {
            if (lower[idx] == ' ' || lower[idx] == ')' || lower[idx] == ']') {
                break;
            }
            res.push_back(lower[idx]);
            ++idx;
        }
        return CleanVersion(res);
    };
    if (auto r = extract_after("rev "); !r.empty()) {
        return "Rev " + r;
    }
    if (auto v = extract_after("ver "); !v.empty()) {
        return v;
    }
    // Look for (1.2) / (1.0.1)
    for (std::size_t i = 0; i < filename.size(); ++i) {
        if ((filename[i] == '(' || filename[i] == 'v' || filename[i] == 'V') && i + 1 < filename.size() &&
            std::isdigit(static_cast<unsigned char>(filename[i + 1]))) {
            std::size_t j = i + 1;
            bool has_dot = false;
            std::string tok;
            while (j < filename.size() &&
                   (std::isdigit(static_cast<unsigned char>(filename[j])) || filename[j] == '.')) {
                if (filename[j] == '.') {
                    has_dot = true;
                }
                tok.push_back(filename[j]);
                ++j;
            }
            if (has_dot && tok.size() >= 3) {
                return tok;
            }
        }
    }
    return {};
}

std::vector<std::string> TokenizeVer(std::string s) {
    s = ToLowerAscii(CleanVersion(s));
    std::vector<std::string> out;
    std::string cur;
    int mode = 0; // 1 digit, 2 alpha
    for (char ch : s) {
        if (std::isdigit(static_cast<unsigned char>(ch))) {
            if (mode == 2 && !cur.empty()) {
                out.push_back(cur);
                cur.clear();
            }
            mode = 1;
            cur.push_back(ch);
        } else if (std::isalpha(static_cast<unsigned char>(ch))) {
            if (mode == 1 && !cur.empty()) {
                out.push_back(cur);
                cur.clear();
            }
            mode = 2;
            cur.push_back(ch);
        } else {
            if (!cur.empty()) {
                out.push_back(cur);
                cur.clear();
            }
            mode = 0;
        }
    }
    if (!cur.empty()) {
        out.push_back(cur);
    }
    // Filter noise words "rev", "revision"
    std::vector<std::string> filtered;
    for (const auto& t : out) {
        if (t != "rev" && t != "revision" && t != "build") {
            filtered.push_back(t);
        }
    }
    return filtered;
}

// Returns > 0 when remote > local
int CompareVersions(const std::string& remote, const std::string& local) {
    const std::string rc = CleanVersion(remote);
    const std::string lc = CleanVersion(local);
    if (rc.empty() || lc.empty() || ToLowerAscii(rc) == ToLowerAscii(lc)) {
        return 0;
    }
    const auto rt = TokenizeVer(rc);
    const auto lt = TokenizeVer(lc);
    const std::size_t n = std::max(rt.size(), lt.size());
    for (std::size_t i = 0; i < n; ++i) {
        const std::string r = i < rt.size() ? rt[i] : "";
        const std::string l = i < lt.size() ? lt[i] : "";
        if (r == l) {
            continue;
        }
        auto parse_num = [](const std::string& tok) -> std::optional<long long> {
            if (tok.empty()) {
                return std::nullopt;
            }
            for (char c : tok) {
                if (!std::isdigit(static_cast<unsigned char>(c))) {
                    return std::nullopt;
                }
            }
            return std::stoll(tok);
        };
        const auto rn = parse_num(r);
        const auto ln = parse_num(l);
        if (rn && ln) {
            if (*rn != *ln) {
                return *rn > *ln ? 1 : -1;
            }
            continue;
        }
        if (rn && l.empty()) {
            if (*rn > 0) {
                return 1;
            }
            continue;
        }
        if (ln && r.empty()) {
            if (*ln > 0) {
                return -1;
            }
            continue;
        }
        return r > l ? 1 : -1;
    }
    return 0;
}

std::string IndexFilePath() {
    return FileUtil::GetUserPath(FileUtil::UserPath::ConfigDir) + "sgw_3ds_installed_index.json";
}

struct QtInstalledRecord {
    std::string path;
    int game_id = 0;
    int translation_release_id = 0;
    std::string version;
    int translation_build = 0;
    bool is_rus = false;
};

std::vector<QtInstalledRecord> LoadInstalledIndex() {
    std::vector<QtInstalledRecord> res;
    std::ifstream in(Utf8ToPath(IndexFilePath()), std::ios::binary);
    if (!in.is_open()) {
        return res;
    }
    try {
        nlohmann::json arr;
        in >> arr;
        if (!arr.is_array()) {
            return res;
        }
        for (const auto& obj : arr) {
            if (!obj.is_object()) {
                continue;
            }
            QtInstalledRecord rec;
            rec.path = obj.value("path", "");
            rec.game_id = obj.value("game_id", 0);
            rec.translation_release_id = obj.value("translation_release_id", 0);
            rec.version = obj.value("version", "");
            rec.translation_build = obj.value("translation_build", 0);
            rec.is_rus = obj.value("is_rus", false);
            if (!rec.path.empty()) {
                res.push_back(std::move(rec));
            }
        }
    } catch (...) {
    }
    return res;
}

void SaveInstalledIndex(const std::vector<QtInstalledRecord>& records) {
    try {
        nlohmann::json arr = nlohmann::json::array();
        for (const auto& r : records) {
            arr.push_back({
                {"path", r.path},
                {"game_id", r.game_id},
                {"translation_release_id", r.translation_release_id},
                {"version", r.version},
                {"translation_build", r.translation_build},
                {"is_rus", r.is_rus},
            });
        }
        std::ofstream out(Utf8ToPath(IndexFilePath()), std::ios::binary | std::ios::trunc);
        out << arr.dump(2);
    } catch (...) {
    }
}

void UpsertInstalledIndex(const QtInstalledRecord& new_rec, const std::string& old_path) {
    auto list = LoadInstalledIndex();
    list.erase(std::remove_if(list.begin(), list.end(),
                              [&](const QtInstalledRecord& r) {
                                  return r.path == new_rec.path || (!old_path.empty() && r.path == old_path);
                              }),
               list.end());
    list.push_back(new_rec);
    SaveInstalledIndex(list);
}

struct LocalRomEntry {
    std::string path;
    std::string filename;
    std::string normalized_title;
    std::string version;
    bool is_rus = false;
};

std::vector<LocalRomEntry> ScanLocalRoms() {
    std::vector<LocalRomEntry> found;
    auto is_playable_path = [](const std::filesystem::path& p) {
        const std::string ext = ToLowerAscii(PathToUtf8(p.extension()));
        for (const char* valid : PLAYABLE_EXTS) {
            if (ext == valid) {
                return true;
            }
        }
        return false;
    };

    for (const auto& dir : UISettings::values.game_dirs) {
        const std::string dir_utf8 = dir.path.toStdString();
        if (dir_utf8.empty()) {
            continue;
        }
        std::error_code ec;
        const auto root = Utf8ToPath(dir_utf8);
        if (!std::filesystem::exists(root, ec) || !std::filesystem::is_directory(root, ec)) {
            continue;
        }
        auto handle_entry = [&](const std::filesystem::directory_entry& entry) {
            if (!entry.is_regular_file(ec)) {
                return;
            }
            if (!is_playable_path(entry.path())) {
                return;
            }
            LocalRomEntry rom;
            rom.path = PathToUtf8(entry.path());
            rom.filename = PathToUtf8(entry.path().filename());
            rom.normalized_title = NormalizeTitleForMatch(rom.filename);
            rom.version = ExtractVersionFromName(rom.filename);
            rom.is_rus = HasRusHint(rom.filename);
            found.push_back(std::move(rom));
        };
        if (dir.deep_scan) {
            for (const auto& entry :
                 std::filesystem::recursive_directory_iterator(root, std::filesystem::directory_options::skip_permission_denied, ec)) {
                handle_entry(entry);
            }
        } else {
            for (const auto& entry : std::filesystem::directory_iterator(root, ec)) {
                handle_entry(entry);
            }
        }
    }
    return found;
}

#ifdef _WIN32
std::optional<std::string> WinHttpFetchString(const std::string& host, const std::string& path) {
    const std::wstring whost(host.begin(), host.end());
    const std::wstring wpath(path.begin(), path.end());
    HINTERNET hSession = WinHttpOpen(L"STORM-3DS-Client/1.13.0", WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY,
                                     WINHTTP_NO_PROXY_NAME, WINHTTP_NO_PROXY_BYPASS, 0);
    if (!hSession) {
        return std::nullopt;
    }
    WinHttpSetTimeouts(hSession, 10000, 10000, 30000, 30000);
    HINTERNET hConnect = WinHttpConnect(hSession, whost.c_str(), INTERNET_DEFAULT_HTTPS_PORT, 0);
    if (!hConnect) {
        WinHttpCloseHandle(hSession);
        return std::nullopt;
    }
    HINTERNET hRequest = WinHttpOpenRequest(hConnect, L"GET", wpath.c_str(), nullptr, WINHTTP_NO_REFERER,
                                            WINHTTP_DEFAULT_ACCEPT_TYPES, WINHTTP_FLAG_SECURE);
    if (!hRequest) {
        WinHttpCloseHandle(hConnect);
        WinHttpCloseHandle(hSession);
        return std::nullopt;
    }
    const wchar_t* hdr = L"Accept: application/json\r\nUser-Agent: STORM-3DS-Client/1.13.0\r\n";
    BOOL ok = WinHttpSendRequest(hRequest, hdr, static_cast<DWORD>(-1L), WINHTTP_NO_REQUEST_DATA, 0, 0, 0);
    if (!ok || !WinHttpReceiveResponse(hRequest, nullptr)) {
        WinHttpCloseHandle(hRequest);
        WinHttpCloseHandle(hConnect);
        WinHttpCloseHandle(hSession);
        return std::nullopt;
    }
    DWORD status = 0;
    DWORD ssize = sizeof(status);
    WinHttpQueryHeaders(hRequest, WINHTTP_QUERY_STATUS_CODE | WINHTTP_QUERY_FLAG_NUMBER,
                        WINHTTP_HEADER_NAME_BY_INDEX, &status, &ssize, WINHTTP_NO_HEADER_INDEX);
    if (status < 200 || status >= 400) {
        WinHttpCloseHandle(hRequest);
        WinHttpCloseHandle(hConnect);
        WinHttpCloseHandle(hSession);
        return std::nullopt;
    }
    std::string body;
    DWORD avail = 0;
    while (WinHttpQueryDataAvailable(hRequest, &avail) && avail > 0) {
        std::string chunk(avail, '\0');
        DWORD read = 0;
        if (!WinHttpReadData(hRequest, chunk.data(), avail, &read) || read == 0) {
            break;
        }
        chunk.resize(read);
        body += chunk;
        avail = 0;
    }
    WinHttpCloseHandle(hRequest);
    WinHttpCloseHandle(hConnect);
    WinHttpCloseHandle(hSession);
    return body.empty() ? std::nullopt : std::optional<std::string>(std::move(body));
}

bool WinHttpDownloadToFile(const std::string& full_url, const std::filesystem::path& dest_path,
                           const std::shared_ptr<std::atomic<bool>>& cancelled,
                           std::string& suggested_name, std::uint64_t& out_bytes,
                           int& out_http_status, std::string& out_error_detail,
                           const std::function<void(std::uint64_t, std::uint64_t)>& progress_cb) {
    out_http_status = 0;
    out_error_detail.clear();
    const QUrl parsed_url = QUrl::fromUserInput(QString::fromUtf8(full_url.c_str()));
    const QString encoded_url =
        parsed_url.isValid() ? QString::fromLatin1(parsed_url.toEncoded())
                             : QString::fromUtf8(full_url.c_str());
    std::wstring wurl = encoded_url.toStdWString();
    URL_COMPONENTS uc{};
    uc.dwStructSize = sizeof(uc);
    wchar_t host_buf[256]{};
    wchar_t path_buf[2048]{};
    uc.lpszHostName = host_buf;
    uc.dwHostNameLength = 255;
    uc.lpszUrlPath = path_buf;
    uc.dwUrlPathLength = 2047;
    if (!WinHttpCrackUrl(wurl.c_str(), static_cast<DWORD>(wurl.size()), 0, &uc)) {
        out_error_detail = "Invalid URL";
        return false;
    }

    HINTERNET hSession = WinHttpOpen(L"STORM-3DS-Client/1.13.0", WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY,
                                     WINHTTP_NO_PROXY_NAME, WINHTTP_NO_PROXY_BYPASS, 0);
    if (!hSession) {
        out_error_detail = "WinHttpOpen failed";
        return false;
    }
    WinHttpSetTimeouts(hSession, 15000, 15000, 60000, 60000);
    HINTERNET hConnect = WinHttpConnect(hSession, uc.lpszHostName, uc.nPort, 0);
    if (!hConnect) {
        WinHttpCloseHandle(hSession);
        out_error_detail = "WinHttpConnect failed";
        return false;
    }
    const DWORD flags = (uc.nScheme == INTERNET_SCHEME_HTTPS) ? WINHTTP_FLAG_SECURE : 0;
    HINTERNET hRequest = WinHttpOpenRequest(hConnect, L"GET", uc.lpszUrlPath, nullptr,
                                            WINHTTP_NO_REFERER, WINHTTP_DEFAULT_ACCEPT_TYPES, flags);
    if (!hRequest) {
        WinHttpCloseHandle(hConnect);
        WinHttpCloseHandle(hSession);
        out_error_detail = "WinHttpOpenRequest failed";
        return false;
    }
    DWORD redir = WINHTTP_OPTION_REDIRECT_POLICY_ALWAYS;
    WinHttpSetOption(hRequest, WINHTTP_OPTION_REDIRECT_POLICY, &redir, sizeof(redir));

    const wchar_t* hdr = L"User-Agent: STORM-3DS-Client/1.13.0\r\nAccept: */*\r\n";
    BOOL sent = WinHttpSendRequest(hRequest, hdr, static_cast<DWORD>(-1L), WINHTTP_NO_REQUEST_DATA, 0, 0, 0);
    if (!sent || !WinHttpReceiveResponse(hRequest, nullptr)) {
        WinHttpCloseHandle(hRequest);
        WinHttpCloseHandle(hConnect);
        WinHttpCloseHandle(hSession);
        out_error_detail = "Network connection failed";
        return false;
    }
    DWORD status = 0;
    DWORD ssize = sizeof(status);
    WinHttpQueryHeaders(hRequest, WINHTTP_QUERY_STATUS_CODE | WINHTTP_QUERY_FLAG_NUMBER,
                        WINHTTP_HEADER_NAME_BY_INDEX, &status, &ssize, WINHTTP_NO_HEADER_INDEX);
    out_http_status = static_cast<int>(status);

    wchar_t ct_buf[256]{};
    DWORD ct_sz = sizeof(ct_buf);
    std::string content_type;
    if (WinHttpQueryHeaders(hRequest, WINHTTP_QUERY_CONTENT_TYPE, WINHTTP_HEADER_NAME_BY_INDEX,
                            ct_buf, &ct_sz, WINHTTP_NO_HEADER_INDEX)) {
        content_type = ToLowerAscii(QString::fromWCharArray(ct_buf).toStdString());
    }

    const bool bad_type = content_type.find("text/html") != std::string::npos ||
                          content_type.find("application/json") != std::string::npos;

    if (status < 200 || status >= 400 || bad_type) {
        std::string err_body;
        DWORD avail_err = 0;
        if (WinHttpQueryDataAvailable(hRequest, &avail_err) && avail_err > 0) {
            std::string chunk(std::min<DWORD>(avail_err, 4096), '\0');
            DWORD read_err = 0;
            if (WinHttpReadData(hRequest, chunk.data(), static_cast<DWORD>(chunk.size()), &read_err) && read_err > 0) {
                chunk.resize(read_err);
                err_body = chunk;
            }
        }
        const auto j = nlohmann::json::parse(err_body, nullptr, false);
        if (j.is_object()) {
            const std::string api_err = SafeJsonString(j, "error");
            if (!api_err.empty()) {
                out_error_detail = "HTTP " + std::to_string(out_http_status) + ": " + api_err;
            }
        }
        if (out_error_detail.empty()) {
            out_error_detail = "HTTP " + std::to_string(out_http_status);
        }
        WinHttpCloseHandle(hRequest);
        WinHttpCloseHandle(hConnect);
        WinHttpCloseHandle(hSession);
        return false;
    }

    // Content-Length
    std::uint64_t total_bytes = 0;
    wchar_t len_buf[64]{};
    DWORD len_sz = sizeof(len_buf);
    if (WinHttpQueryHeaders(hRequest, WINHTTP_QUERY_CONTENT_LENGTH, WINHTTP_HEADER_NAME_BY_INDEX, len_buf,
                            &len_sz, WINHTTP_NO_HEADER_INDEX)) {
        total_bytes = std::wcstoull(len_buf, nullptr, 10);
    }

    // Content-Disposition filename
    wchar_t cd_buf[512]{};
    DWORD cd_sz = sizeof(cd_buf);
    if (WinHttpQueryHeaders(hRequest, WINHTTP_QUERY_CONTENT_DISPOSITION, WINHTTP_HEADER_NAME_BY_INDEX, cd_buf,
                            &cd_sz, WINHTTP_NO_HEADER_INDEX)) {
        const QString cd = QString::fromWCharArray(cd_buf);
        const int idx = cd.indexOf(QStringLiteral("filename="), 0, Qt::CaseInsensitive);
        if (idx >= 0) {
            QString fn = cd.mid(idx + 9).trimmed();
            if (fn.startsWith(QLatin1Char('"'))) {
                fn.remove(0, 1);
            }
            const int endq = fn.indexOf(QLatin1Char('"'));
            if (endq >= 0) {
                fn = fn.left(endq);
            }
            const int semi = fn.indexOf(QLatin1Char(';'));
            if (semi >= 0) {
                fn = fn.left(semi);
            }
            suggested_name = fn.trimmed().toStdString();
        }
    }

    std::ofstream out(dest_path, std::ios::binary | std::ios::trunc);
    if (!out.is_open()) {
        WinHttpCloseHandle(hRequest);
        WinHttpCloseHandle(hConnect);
        WinHttpCloseHandle(hSession);
        return false;
    }

    std::uint64_t written = 0;
    std::vector<char> buf(65536);
    DWORD avail = 0;
    while (WinHttpQueryDataAvailable(hRequest, &avail) && avail > 0) {
        if (cancelled && cancelled->load()) {
            out.close();
            WinHttpCloseHandle(hRequest);
            WinHttpCloseHandle(hConnect);
            WinHttpCloseHandle(hSession);
            return false;
        }
        while (avail > 0) {
            const DWORD to_read = std::min<DWORD>(avail, static_cast<DWORD>(buf.size()));
            DWORD read = 0;
            if (!WinHttpReadData(hRequest, buf.data(), to_read, &read) || read == 0) {
                avail = 0;
                break;
            }
            out.write(buf.data(), static_cast<std::streamsize>(read));
            written += read;
            avail -= read;
            progress_cb(written, total_bytes);
        }
    }
    out.flush();
    out.close();

    WinHttpCloseHandle(hRequest);
    WinHttpCloseHandle(hConnect);
    WinHttpCloseHandle(hSession);

    if (written == 0 || (total_bytes > 0 && written < total_bytes)) {
        return false;
    }
    out_bytes = written;
    return true;
}
#endif

std::optional<std::string> FetchFirstHost(const std::string& path) {
#ifdef _WIN32
    for (const char* host : SGW_HOSTS) {
        if (auto res = WinHttpFetchString(host, path)) {
            return res;
        }
    }
#endif
    return std::nullopt;
}

std::vector<std::string> ExpandFallbackUrls(const std::vector<std::string>& raw_urls) {
    std::vector<std::string> out;
    auto push_unique = [&](const std::string& u) {
        if (!u.empty() && std::find(out.begin(), out.end(), u) == out.end()) {
            out.push_back(u);
        }
    };
    for (const auto& u : raw_urls) {
        if (u.empty()) {
            continue;
        }
        if (u.rfind("http://", 0) == 0 || u.rfind("https://", 0) == 0) {
            push_unique(u);
            for (const char* host : SGW_HOSTS) {
                if (u.find(host) != std::string::npos) {
                    for (const char* mirror : SGW_HOSTS) {
                        if (std::string(host) != mirror) {
                            std::string swapped = u;
                            const auto pos = swapped.find(host);
                            swapped.replace(pos, std::string(host).size(), mirror);
                            push_unique(swapped);
                        }
                    }
                }
            }
        } else {
            const std::string path = (!u.empty() && u[0] == '/') ? u : ("/" + u);
            for (const char* host : SGW_HOSTS) {
                push_unique(std::string("https://") + host + path);
            }
        }
    }
    return out;
}

std::string FormatByteSize(std::uint64_t bytes) {
    if (bytes < 1024ULL) {
        return std::to_string(bytes) + " B";
    }
    const double kb = static_cast<double>(bytes) / 1024.0;
    if (kb < 1024.0) {
        return QString::number(kb, 'f', 1).toStdString() + " KB";
    }
    const double mb = kb / 1024.0;
    if (mb < 1024.0) {
        return QString::number(mb, 'f', 1).toStdString() + " MB";
    }
    const double gb = mb / 1024.0;
    return QString::number(gb, 'f', 2).toStdString() + " GB";
}

} // namespace

SgwStoreDialog::SgwStoreDialog(QWidget* parent) : QDialog(parent) {
    setWindowTitle(tr("STORM GAMES WORLD - Nintendo 3DS & New 3DS"));
    resize(1120, 620);

    auto* root = new QVBoxLayout(this);
    root->setContentsMargins(14, 14, 14, 14);
    root->setSpacing(10);

    auto* top_row = new QHBoxLayout();
    search_edit = new QLineEdit(this);
    search_edit->setPlaceholderText(tr("Search Nintendo 3DS and New Nintendo 3DS games..."));
    filter_combo = new QComboBox(this);
    filter_combo->addItem(tr("All Platforms"), 0);
    filter_combo->addItem(tr("Nintendo 3DS"), 1);
    filter_combo->addItem(tr("New Nintendo 3DS"), 2);
    filter_combo->addItem(tr("Russian Translations (RUS)"), 3);
    filter_combo->addItem(tr("Available Updates"), 4);
    refresh_btn = new QPushButton(tr("Refresh"), this);

    top_row->addWidget(search_edit, 1);
    top_row->addWidget(filter_combo);
    top_row->addWidget(refresh_btn);
    root->addLayout(top_row);

    table = new QTableWidget(0, 10, this);
    table->setHorizontalHeaderLabels({
        tr("Title"),
        tr("Platform"),
        tr("Region"),
        tr("Version"),
        tr("Code Name"),
        tr("Title ID"),
        tr("Translator"),
        tr("Translation Version"),
        tr("Size"),
        tr("Library Status"),
    });
    table->setSelectionBehavior(QAbstractItemView::SelectRows);
    table->setSelectionMode(QAbstractItemView::SingleSelection);
    table->setEditTriggers(QAbstractItemView::NoEditTriggers);
    table->horizontalHeader()->setSectionResizeMode(0, QHeaderView::Stretch);
    for (int col = 1; col < 10; ++col) {
        table->horizontalHeader()->setSectionResizeMode(col, QHeaderView::ResizeToContents);
    }
    root->addWidget(table, 1);

    auto* bottom_row = new QHBoxLayout();
    status_label = new QLabel(tr("Loading catalog from STORM GAMES WORLD..."), this);
    progress_bar = new QProgressBar(this);
    progress_bar->setRange(0, 100);
    progress_bar->setValue(0);
    progress_bar->setVisible(false);
    progress_bar->setFixedWidth(220);

    action_btn = new QPushButton(tr("Download"), this);
    action_btn->setEnabled(false);
    cancel_btn = new QPushButton(tr("Cancel"), this);
    cancel_btn->setVisible(false);

    bottom_row->addWidget(status_label, 1);
    bottom_row->addWidget(progress_bar);
    bottom_row->addWidget(action_btn);
    bottom_row->addWidget(cancel_btn);
    root->addLayout(bottom_row);

    ApplyThemeStyling();

    connect(search_edit, &QLineEdit::textChanged, this, &SgwStoreDialog::OnSearchOrFilterChanged);
    connect(filter_combo, QOverload<int>::of(&QComboBox::currentIndexChanged), this,
            &SgwStoreDialog::OnSearchOrFilterChanged);
    connect(refresh_btn, &QPushButton::clicked, this, &SgwStoreDialog::OnRefreshClicked);
    connect(action_btn, &QPushButton::clicked, this, &SgwStoreDialog::OnActionClicked);
    connect(cancel_btn, &QPushButton::clicked, this, &SgwStoreDialog::OnCancelClicked);
    connect(table, &QTableWidget::itemSelectionChanged, this, &SgwStoreDialog::OnSelectionChanged);
    connect(table, &QTableWidget::cellDoubleClicked, this, [this](int, int) { OnActionClicked(); });

    StartCatalogLoad();
}

SgwStoreDialog::~SgwStoreDialog() {
    if (dialog_closed) {
        dialog_closed->store(true);
    }
    if (download_cancelled) {
        download_cancelled->store(true);
    }
}

void SgwStoreDialog::ApplyThemeStyling() {
    const auto& th = StormTheme::CurrentTheme();
    const QString qss = QStringLiteral(
        "QDialog { background-color: %1; color: %2; }"
        "QLineEdit, QComboBox, QTableWidget { background-color: %3; color: %2; border: 1px solid %4; border-radius: 6px; padding: 5px; }"
        "QHeaderView::section { background-color: %5; color: %6; border: none; padding: 6px; font-weight: bold; }"
        "QTableWidget::item:selected { background-color: %7; color: %8; }"
        "QPushButton { background-color: %5; color: %2; border: 1px solid %4; border-radius: 6px; padding: 6px 14px; font-weight: bold; }"
        "QPushButton:hover { border-color: %9; }"
        "QProgressBar { background-color: %5; border: 1px solid %4; border-radius: 5px; text-align: center; color: %2; }"
        "QProgressBar::chunk { background-color: %9; border-radius: 4px; }"
        "QLabel { color: %6; }")
                            .arg(th.bg, th.text_primary, th.card, th.border, th.surface_alt,
                                 th.text_secondary, th.selection_bg, th.selection_fg, th.accent);
    setStyleSheet(qss);
}

void SgwStoreDialog::StartCatalogLoad() {
    refresh_btn->setEnabled(false);
    status_label->setText(tr("Loading catalog from STORM GAMES WORLD..."));

    QPointer<SgwStoreDialog> self(this);
    const auto closed_flag = dialog_closed;
    std::thread([self, closed_flag]() {
        std::vector<SgwQtStoreItem> loaded;
        std::string err_msg;

        try {
            struct TrData {
                int id = 0;
                int game_id = 0;
                std::string platform;
                std::string version;
                int build = 0;
                std::string game_version;
                std::string author;
                std::string tr_type;
                std::string progress;
                std::string title;
                std::string raw_title;
                std::string regions;
                std::string code_name;
                std::string serial_id;
                std::string file_url;
                std::string file_name;
                std::string file_size;
                int downloads = 0;
                bool is_current = true;
            };
            std::map<int, TrData> best_tr_by_game;
            std::set<int> consumed_tr_games;

            const std::array<std::pair<int, const char*>, 2> platforms = {{
                {180, "Nintendo 3DS"},
                {519, "New Nintendo 3DS"},
            }};

            // Fetch /api/translations?mode=games per platform strictly for 3DS / New 3DS
            for (const auto& [pid, pname_def] : platforms) {
                const auto tr_raw = FetchFirstHost("/api/translations?mode=games&platformId=" + std::to_string(pid) + "&onlyTranslated=true");
                if (!tr_raw) continue;
                const auto tr_json = nlohmann::json::parse(*tr_raw, nullptr, false);
                if (!tr_json.is_object() || !tr_json.contains("games") || !tr_json["games"].is_array()) continue;
                for (const auto& g : tr_json["games"]) {
                    if (!g.is_object()) continue;
                    const int gid = g.value("id", 0);
                    if (gid <= 0) continue;
                    std::string pname = pname_def;
                    if (g.contains("platform") && g["platform"].is_object()) {
                        const std::string p = SafeJsonString(g["platform"], "name");
                        if (!p.empty()) pname = p;
                    }
                    std::string gtitle = SafeJsonString(g, "title");
                    if (gtitle.empty()) gtitle = SafeJsonString(g, "correctTitle");
                    if (gtitle.empty()) gtitle = SafeJsonString(g, "correctTitle2");
                    if (gtitle.empty()) gtitle = SafeJsonString(g, "finalTitle");
                    const std::string ftitle = SafeJsonString(g, "finalTitle");
                    const ParsedModInfo gmods = g.contains("mods") ? ParseModsTranslationInfo(g["mods"]) : ParsedModInfo{};
                    const std::string gregs = ExtractRegionsString(g, ftitle);
                    const std::string gcode = ExtractCodeNameString(g, ftitle);
                    const std::string gserial = ExtractSerialIdString(g, ftitle);

                    if (!g.contains("translationReleases") || !g["translationReleases"].is_array()) continue;
                    for (const auto& r : g["translationReleases"]) {
                        if (!r.is_object() || r.value("isDeleted", false)) continue;
                        const std::string deleted_at = SafeJsonString(r, "deletedAt");
                        if (!deleted_at.empty()) continue;
                        const std::string furl = SafeJsonString(r, "fileUrl");
                        const int rel_id = r.value("id", 0);
                        if (furl.empty() && rel_id <= 0) continue;

                        TrData tr;
                        tr.id = rel_id;
                        tr.game_id = gid;
                        tr.platform = pname;
                        tr.version = CleanVersion(SafeJsonString(r, "version"));
                        if (tr.version.empty()) tr.version = gmods.translation_version;
                        tr.build = r.value("internalBuild", 0);
                        tr.game_version = CleanVersion(SafeJsonString(r, "gameVersion"));
                        if (tr.game_version.empty()) tr.game_version = CleanVersion(SafeJsonString(g, "version"));
                        tr.author = SafeJsonString(r, "author");
                        if (tr.author.empty()) tr.author = gmods.translator;
                        tr.tr_type = FormatTrType(SafeJsonString(r, "translationType"));
                        if (r.contains("progress") && !r["progress"].is_null()) {
                            if (r["progress"].is_number()) {
                                tr.progress = std::to_string(r["progress"].get<int>()) + "%";
                            } else if (r["progress"].is_string()) {
                                tr.progress = SafeJsonString(r, "progress");
                            }
                        }
                        tr.title = gtitle;
                        tr.raw_title = !ftitle.empty() ? ftitle : gtitle;
                        tr.regions = gregs;
                        tr.code_name = gcode;
                        tr.serial_id = gserial;
                        tr.file_url = furl;
                        tr.file_name = SafeJsonString(r, "fileName");
                        tr.file_size = SafeJsonString(r, "fileSize");
                        if (tr.file_size.empty()) tr.file_size = SafeJsonString(g, "size");
                        tr.downloads = r.value("downloads", 0);
                        tr.is_current = r.value("isCurrent", true);

                        auto it = best_tr_by_game.find(gid);
                        bool replace = (it == best_tr_by_game.end());
                        if (!replace) {
                            if (tr.is_current != it->second.is_current) {
                                replace = tr.is_current;
                            } else {
                                const int vc = CompareVersions(tr.version, it->second.version);
                                replace = (vc > 0) || (vc == 0 && (tr.build > it->second.build || (tr.build == it->second.build && tr.id > it->second.id)));
                            }
                        }
                        if (replace) {
                            best_tr_by_game[gid] = std::move(tr);
                        }
                    }
                }
            }

            bool any_catalog_ok = false;
            for (const auto& [pid, pname_def] : platforms) {
                const auto games_raw = FetchFirstHost("/api/games?platformId=" + std::to_string(pid));
                if (!games_raw) continue;
                any_catalog_ok = true;
                const auto games_json = nlohmann::json::parse(*games_raw, nullptr, false);
                if (!games_json.is_array()) continue;
                for (const auto& g : games_json) {
                    if (!g.is_object()) continue;
                    std::string pname = SafeJsonString(g, "platformName");
                    if (pname.empty() && g.contains("platform") && g["platform"].is_object()) {
                        pname = SafeJsonString(g["platform"], "name");
                    }
                    if (pname.empty()) pname = pname_def;
                    if (!Is3dsPlatformName(pname)) continue;

                    const int gid = g.value("id", 0);
                    if (gid <= 0) continue;
                    const bool has_file = g.value("fileExists", false) || g.value("hasFile", false);
                    auto tr_it = best_tr_by_game.find(gid);
                    const bool has_tr = (tr_it != best_tr_by_game.end());

                    SgwQtStoreItem item;
                    item.key = "game_" + std::to_string(gid);
                    item.game_id = gid;

                    std::string title = SafeJsonString(g, "title");
                    if (title.empty()) title = SafeJsonString(g, "correctTitle");
                    if (title.empty()) title = SafeJsonString(g, "correctTitle2");
                    if (title.empty()) title = SafeJsonString(g, "finalTitle");
                    const std::string ftitle = SafeJsonString(g, "finalTitle");

                    item.title = title;
                    item.raw_title = !ftitle.empty() ? ftitle : title;
                    item.platform_name = pname;
                    item.is_new_3ds = (pid == 519) || (ToLowerAscii(pname).find("new") != std::string::npos);
                    item.regions = ExtractRegionsString(g, ftitle);
                    item.catalog_version = CleanVersion(SafeJsonString(g, "version"));
                    item.code_name = ExtractCodeNameString(g, ftitle);
                    item.serial_id = ExtractSerialIdString(g, ftitle);
                    item.size_label = SafeJsonString(g, "size");
                    item.has_catalog_file = has_file;
                    item.has_ra = g.value("retroachievements", false);
                    item.is_recommended = g.value("isRecommended", false);
                    item.downloads = g.value("downloads", 0);

                    const ParsedModInfo mods_info = g.contains("mods") ? ParseModsTranslationInfo(g["mods"]) : ParsedModInfo{};
                    if (mods_info.has_rus_mod) {
                        item.has_rus = true;
                    }
                    if (!mods_info.translator.empty()) {
                        item.translation_author = mods_info.translator;
                    }
                    if (!mods_info.translation_version.empty()) {
                        item.translation_version = mods_info.translation_version;
                    }
                    item.is_storm_team = mods_info.is_storm_team;

                    if (g.contains("textLangs") && g["textLangs"].is_array()) {
                        for (const auto& l : g["textLangs"]) {
                            if (l.is_string() && ToLowerAscii(l.get<std::string>()).find("rus") != std::string::npos) {
                                item.has_rus = true;
                            }
                        }
                    }

                    if (has_tr) {
                        consumed_tr_games.insert(gid);
                        item.has_rus = true;
                        item.translation_release_id = tr_it->second.id;
                        if (!tr_it->second.version.empty()) {
                            item.translation_version = tr_it->second.version;
                        }
                        item.translation_build = tr_it->second.build;
                        if (!tr_it->second.author.empty()) {
                            item.translation_author = tr_it->second.author;
                        }
                        item.translation_type = tr_it->second.tr_type;
                        item.translation_progress = tr_it->second.progress;
                        item.translation_url = tr_it->second.file_url;
                        item.translation_file_name = tr_it->second.file_name;
                        if (item.size_label.empty()) item.size_label = tr_it->second.file_size;
                        if (item.catalog_version.empty()) item.catalog_version = tr_it->second.game_version;
                        item.downloads += tr_it->second.downloads;
                        if (ToLowerAscii(item.translation_author).find("storm") != std::string::npos) {
                            item.is_storm_team = true;
                        }
                    }
                    item.effective_version =
                        !item.translation_version.empty() ? item.translation_version : item.catalog_version;
                    loaded.push_back(std::move(item));
                }
            }

            if (!any_catalog_ok && best_tr_by_game.empty()) {
                err_msg = "Failed to connect to STORM GAMES WORLD";
            } else {
                // Standalone /translations entries absent from main platform catalog
                for (const auto& [gid, tr] : best_tr_by_game) {
                    if (consumed_tr_games.count(gid)) continue;
                    SgwQtStoreItem item;
                    item.key = "tr_" + std::to_string(tr.id);
                    item.game_id = tr.game_id;
                    item.translation_release_id = tr.id;
                    item.title = tr.title;
                    item.raw_title = tr.raw_title;
                    item.platform_name = tr.platform.empty() ? "Nintendo 3DS" : tr.platform;
                    item.is_new_3ds = ToLowerAscii(item.platform_name).find("new") != std::string::npos;
                    item.regions = tr.regions;
                    item.catalog_version = tr.game_version;
                    item.code_name = tr.code_name;
                    item.serial_id = tr.serial_id;
                    item.translation_version = tr.version;
                    item.translation_build = tr.build;
                    item.effective_version = !tr.version.empty() ? tr.version : tr.game_version;
                    item.size_label = tr.file_size;
                    item.translation_author = tr.author;
                    item.translation_type = tr.tr_type;
                    item.translation_progress = tr.progress;
                    item.translation_url = tr.file_url;
                    item.translation_file_name = tr.file_name;
                    item.has_rus = true;
                    item.is_storm_team = ToLowerAscii(tr.author).find("storm") != std::string::npos;
                    item.downloads = tr.downloads;
                    loaded.push_back(std::move(item));
                }

                // Match local library & check updates
                const auto local_roms = ScanLocalRoms();
                const auto tracked = LoadInstalledIndex();

                for (auto& item : loaded) {
                    const std::string item_norm = NormalizeTitleForMatch(item.title);
                    const std::string raw_norm = NormalizeTitleForMatch(item.raw_title);
                    const QtInstalledRecord* tr_rec = nullptr;
                    for (const auto& rec : tracked) {
                        if (item.game_id > 0 && rec.game_id == item.game_id) {
                            tr_rec = &rec;
                            break;
                        }
                    }

                    const LocalRomEntry* matched = nullptr;
                    if (tr_rec) {
                        for (const auto& rom : local_roms) {
                            if (rom.path == tr_rec->path) {
                                matched = &rom;
                                break;
                            }
                        }
                    }
                    if (!matched) {
                        for (const auto& rom : local_roms) {
                            if (!rom.normalized_title.empty() && rom.normalized_title.size() >= 3 &&
                                (rom.normalized_title == item_norm || rom.normalized_title == raw_norm)) {
                                matched = &rom;
                                break;
                            }
                        }
                    }

                    if (matched) {
                        item.matched_local_path = matched->path;
                        const std::string local_ver =
                            (tr_rec && !tr_rec->version.empty()) ? CleanVersion(tr_rec->version) : matched->version;
                        const bool local_rus = tr_rec ? tr_rec->is_rus : matched->is_rus;
                        const int local_build = tr_rec ? tr_rec->translation_build : 0;
                        item.matched_local_version = local_ver;

                        if ((!item.translation_url.empty() || item.translation_release_id > 0 || !item.translation_version.empty()) &&
                            local_rus &&
                            ((item.translation_build > 0 && local_build > 0 && item.translation_build > local_build) ||
                             (!item.translation_version.empty() && !local_ver.empty() &&
                              CompareVersions(item.translation_version, local_ver) > 0))) {
                            item.update_available = true;
                            item.update_label = (local_ver.empty() ? "RUS" : local_ver) + " -> " +
                                                item.translation_version;
                        } else if (!item.catalog_version.empty() && !local_ver.empty() &&
                                   CompareVersions(item.catalog_version, local_ver) > 0) {
                            item.update_available = true;
                            item.update_label = local_ver + " -> " + item.catalog_version;
                        } else if (!local_rus && (!item.translation_url.empty() || item.translation_release_id > 0)) {
                            item.update_available = true;
                            item.update_label = (local_ver.empty() ? "ENG" : local_ver) + " -> RUS " +
                                                item.translation_version;
                        }
                    }
                }

                std::sort(loaded.begin(), loaded.end(), [](const SgwQtStoreItem& a, const SgwQtStoreItem& b) {
                    if (a.update_available != b.update_available) {
                        return a.update_available > b.update_available;
                    }
                    if (a.has_rus != b.has_rus) {
                        return a.has_rus > b.has_rus;
                    }
                    if (a.downloads != b.downloads) {
                        return a.downloads > b.downloads;
                    }
                    return ToLowerAscii(a.title) < ToLowerAscii(b.title);
                });
            }
        } catch (...) {
            err_msg = "Failed to parse catalog response";
        }

        if (!closed_flag->load() && self) {
            QMetaObject::invokeMethod(
                self,
                [self, closed_flag, loaded = std::move(loaded), err_msg]() mutable {
                    if (closed_flag->load() || !self) {
                        return;
                    }
                    self->refresh_btn->setEnabled(true);
                    if (!err_msg.empty()) {
                        self->status_label->setText(QString::fromUtf8(err_msg.c_str()));
                        return;
                    }
                    self->all_items = std::move(loaded);
                    self->PopulateTable();
                },
                Qt::QueuedConnection);
        }
    }).detach();
}

void SgwStoreDialog::PopulateTable() {
    table->setRowCount(0);
    visible_indices.clear();

    const QString query = search_edit->text().trimmed().toLower();
    const int filter_idx = filter_combo->currentData().toInt();
    int updates_count = 0;

    for (int i = 0; i < static_cast<int>(all_items.size()); ++i) {
        const auto& item = all_items[i];
        if (item.update_available) {
            ++updates_count;
        }
        if (filter_idx == 1 && item.is_new_3ds) {
            continue;
        }
        if (filter_idx == 2 && !item.is_new_3ds) {
            continue;
        }
        if (filter_idx == 3 && !item.has_rus) {
            continue;
        }
        if (filter_idx == 4 && !item.update_available) {
            continue;
        }
        if (!query.isEmpty()) {
            const QString hay = QString::fromUtf8(
                (item.title + " " + item.raw_title + " " + item.code_name + " " +
                 item.serial_id + " " + item.regions + " " + item.translation_author + " " +
                 item.platform_name).c_str());
            if (!hay.toLower().contains(query)) {
                continue;
            }
        }
        visible_indices.push_back(i);
    }

    table->setRowCount(static_cast<int>(visible_indices.size()));
    for (int r = 0; r < static_cast<int>(visible_indices.size()); ++r) {
        const auto& item = all_items[visible_indices[r]];
        table->setItem(r, 0, new QTableWidgetItem(QString::fromUtf8(item.title.c_str())));
        table->setItem(r, 1, new QTableWidgetItem(QString::fromUtf8(item.platform_name.c_str())));
        table->setItem(r, 2, new QTableWidgetItem(QString::fromUtf8(item.regions.c_str())));
        table->setItem(r, 3, new QTableWidgetItem(QString::fromUtf8(item.catalog_version.c_str())));
        table->setItem(r, 4, new QTableWidgetItem(QString::fromUtf8(item.code_name.c_str())));
        table->setItem(r, 5, new QTableWidgetItem(QString::fromUtf8(item.serial_id.c_str())));
        table->setItem(r, 6, new QTableWidgetItem(QString::fromUtf8(item.translation_author.c_str())));
        table->setItem(r, 7, new QTableWidgetItem(QString::fromUtf8(item.translation_version.c_str())));
        table->setItem(r, 8, new QTableWidgetItem(QString::fromUtf8(item.size_label.c_str())));

        QString status_str;
        if (item.update_available) {
            status_str = tr("Update: %1").arg(QString::fromUtf8(item.update_label.c_str()));
        } else if (!item.matched_local_path.empty()) {
            status_str = tr("Installed");
        } else {
            status_str = tr("Available");
        }
        table->setItem(r, 9, new QTableWidgetItem(status_str));
    }

    status_label->setText(
        tr("Loaded %1 games (%2 updates found)").arg(visible_indices.size()).arg(updates_count));
    UpdateActionButtonState();
}

void SgwStoreDialog::OnSearchOrFilterChanged() {
    PopulateTable();
}

void SgwStoreDialog::OnRefreshClicked() {
    StartCatalogLoad();
}

void SgwStoreDialog::OnSelectionChanged() {
    UpdateActionButtonState();
}

void SgwStoreDialog::UpdateActionButtonState() {
    if (is_downloading.load()) {
        action_btn->setEnabled(false);
        return;
    }
    const int row = table->currentRow();
    if (row < 0 || row >= static_cast<int>(visible_indices.size())) {
        action_btn->setEnabled(false);
        action_btn->setText(tr("Download"));
        return;
    }
    const auto& item = all_items[visible_indices[row]];
    action_btn->setEnabled(item.has_catalog_file || !item.translation_url.empty() || item.translation_release_id > 0);
    if (item.update_available || !item.matched_local_path.empty()) {
        action_btn->setText(tr("Update & Replace"));
    } else {
        action_btn->setText(tr("Download & Install"));
    }
}

std::string SgwStoreDialog::ResolveTargetDirectory(const SgwQtStoreItem& item) {
    if (!item.matched_local_path.empty()) {
        const auto parent = Utf8ToPath(item.matched_local_path).parent_path();
        if (!parent.empty()) {
            return PathToUtf8(parent);
        }
    }
    for (const auto& gd : UISettings::values.game_dirs) {
        if (!gd.path.isEmpty() && QDir(gd.path).exists()) {
            return gd.path.toStdString();
        }
    }
    const QString chosen =
        QFileDialog::getExistingDirectory(this, tr("Select Folder for Nintendo 3DS Games"));
    if (chosen.isEmpty()) {
        return {};
    }
    UISettings::GameDir gd{chosen, false, false};
    if (!UISettings::values.game_dirs.contains(gd)) {
        UISettings::values.game_dirs.append(gd);
    }
    return chosen.toStdString();
}

void SgwStoreDialog::OnActionClicked() {
    if (is_downloading.load()) {
        return;
    }
    const int row = table->currentRow();
    if (row < 0 || row >= static_cast<int>(visible_indices.size())) {
        return;
    }
    const SgwQtStoreItem item = all_items[visible_indices[row]];

    if (!item.matched_local_path.empty()) {
        const QString old_name = QFileInfo(QString::fromUtf8(item.matched_local_path.c_str())).fileName();
        const auto reply = QMessageBox::question(
            this, tr("Confirm Game Update"),
            tr("Download update for %1?\n\nOld file (%2) will be deleted ONLY after the new file is "
               "verified on disk. All Nintendo 3DS saves and quick saves will be preserved.")
                .arg(QString::fromUtf8(item.title.c_str()), old_name),
            QMessageBox::Yes | QMessageBox::No);
        if (reply != QMessageBox::Yes) {
            return;
        }
    }

    const std::string target_dir = ResolveTargetDirectory(item);
    if (target_dir.empty()) {
        return;
    }

    is_downloading.store(true);
    download_cancelled = std::make_shared<std::atomic<bool>>(false);
    action_btn->setEnabled(false);
    refresh_btn->setEnabled(false);
    cancel_btn->setVisible(true);
    progress_bar->setVisible(true);
    progress_bar->setValue(0);
    status_label->setText(tr("Preparing download for %1...").arg(QString::fromUtf8(item.title.c_str())));

    QPointer<SgwStoreDialog> self(this);
    const auto cancel_flag = download_cancelled;
    const auto closed_flag = dialog_closed;
    std::thread([self, item, target_dir, cancel_flag, closed_flag]() {
        bool success = false;
        std::string result_msg;
        std::string final_dest_utf8;

        try {
            // Build prioritized fallback download list matching STORM DS / STORM SWITCH
            std::vector<std::string> raw_urls;
            std::string fallback_name = item.title + ".cci";
            const bool use_translation = !item.translation_url.empty() || item.translation_release_id > 0;

            std::string best_fmt;
            if (item.game_id > 0) {
                const std::string var_path = "/api/games/" + std::to_string(item.game_id) + "/download?variants=1";
                if (const auto var_raw = FetchFirstHost(var_path)) {
                    const auto vj = nlohmann::json::parse(*var_raw, nullptr, false);
                    if (vj.is_object() && vj.contains("variants") && vj["variants"].is_array()) {
                        for (const char* pref : {"cci", "3ds", "zcci", "z3ds", "cxi", "cia", "zip"}) {
                            for (const auto& v : vj["variants"]) {
                                const std::string fmt = ToLowerAscii(v.value("format", ""));
                                if (fmt == pref) {
                                    best_fmt = v.value("format", "");
                                    const std::string fn = SafeJsonString(v, "fileName");
                                    if (!fn.empty()) {
                                        fallback_name = fn;
                                    }
                                    break;
                                }
                            }
                            if (!best_fmt.empty()) {
                                break;
                            }
                        }
                    }
                }
            }

            if (use_translation) {
                if (!item.translation_url.empty()) {
                    raw_urls.push_back(item.translation_url);
                }
                if (item.translation_release_id > 0) {
                    raw_urls.push_back("/dl/" + std::to_string(item.translation_release_id));
                }
                if (item.game_id > 0) {
                    raw_urls.push_back("/dl/game/" + std::to_string(item.game_id));
                }
                if (!item.translation_file_name.empty()) {
                    fallback_name = item.translation_file_name;
                }
            }
            if (item.game_id > 0) {
                if (!best_fmt.empty()) {
                    raw_urls.push_back("/api/games/" + std::to_string(item.game_id) + "/download?format=" + best_fmt);
                }
                raw_urls.push_back("/api/games/" + std::to_string(item.game_id) + "/download");
                if (!use_translation) {
                    raw_urls.push_back("/dl/game/" + std::to_string(item.game_id));
                }
            }

            const auto candidate_urls = ExpandFallbackUrls(raw_urls);

            const std::filesystem::path temp_dir =
                std::filesystem::temp_directory_path() / "storm3ds_sgw_dl";
            std::filesystem::create_directories(temp_dir);
            const std::filesystem::path part_path = temp_dir / "download.part";
            std::error_code ec;
            std::filesystem::remove(part_path, ec);

            std::string suggested_name;
            std::uint64_t dl_bytes = 0;

            auto on_prog = [self, closed_flag](std::uint64_t cur, std::uint64_t total) {
                if (closed_flag->load() || !self) {
                    return;
                }
                const int pct = (total > 0) ? static_cast<int>((cur * 100ULL) / total) : 0;
                const std::string txt = FormatByteSize(cur) +
                                        (total > 0 ? (" / " + FormatByteSize(total)) : "");
                QMetaObject::invokeMethod(
                    self,
                    [self, closed_flag, pct, txt]() {
                        if (closed_flag->load() || !self) {
                            return;
                        }
                        self->progress_bar->setValue(std::clamp(pct, 0, 100));
                        self->status_label->setText(QString::fromUtf8(txt.c_str()));
                    },
                    Qt::QueuedConnection);
            };

            bool dl_ok = false;
            std::string last_dl_error = "Download failed";
            std::string preferred_404_error;
#ifdef _WIN32
            for (const auto& dl_url : candidate_urls) {
                if (cancel_flag->load() || closed_flag->load()) {
                    break;
                }
                std::filesystem::remove(part_path, ec);
                int status_code = 0;
                std::string err_detail;
                if (WinHttpDownloadToFile(dl_url, part_path, cancel_flag,
                                          suggested_name, dl_bytes, status_code, err_detail, on_prog)) {
                    dl_ok = true;
                    break;
                }
                if (!err_detail.empty()) {
                    last_dl_error = err_detail;
                    if (status_code == 404 && preferred_404_error.empty() && err_detail.size() > 8) {
                        preferred_404_error = err_detail;
                    }
                }
            }
#endif
            if (!dl_ok || cancel_flag->load() || closed_flag->load()) {
                result_msg = cancel_flag->load() ? "Download cancelled"
                                                 : (!preferred_404_error.empty() ? preferred_404_error : last_dl_error);
            } else {
                const std::string raw_name = !suggested_name.empty() ? suggested_name : fallback_name;
                std::filesystem::path ready_rom = part_path;
                std::string final_name = raw_name;

                // Handle ZIP extraction cleanly
                const bool looks_zip = ToLowerAscii(raw_name).size() >= 4 &&
                                       ToLowerAscii(raw_name).substr(raw_name.size() - 4) == ".zip";
                if (looks_zip) {
                    const std::filesystem::path zip_path = temp_dir / "archive.zip";
                    const std::filesystem::path extract_dir = temp_dir / "unpacked";
                    std::filesystem::remove_all(extract_dir, ec);
                    std::filesystem::create_directories(extract_dir, ec);
                    std::filesystem::rename(part_path, zip_path, ec);

                    QProcess proc;
                    proc.start(QStringLiteral("tar"),
                               {QStringLiteral("-xf"), QString::fromStdWString(zip_path.wstring()),
                                QStringLiteral("-C"), QString::fromStdWString(extract_dir.wstring())});
                    proc.waitForFinished(-1);

                    ready_rom.clear();
                    for (const auto& entry : std::filesystem::recursive_directory_iterator(extract_dir, ec)) {
                        if (!entry.is_regular_file(ec)) {
                            continue;
                        }
                        const std::string ext = ToLowerAscii(PathToUtf8(entry.path().extension()));
                        for (const char* valid : PLAYABLE_EXTS) {
                            if (ext == valid) {
                                ready_rom = entry.path();
                                final_name = PathToUtf8(entry.path().filename());
                                break;
                            }
                        }
                        if (!ready_rom.empty()) {
                            break;
                        }
                    }
                    std::filesystem::remove(zip_path, ec);
                }

                if (ready_rom.empty() || !std::filesystem::is_regular_file(ready_rom, ec)) {
                    result_msg = "No playable 3DS ROM found inside downloaded package";
                } else {
                    const std::uint64_t expected_size = std::filesystem::file_size(ready_rom, ec);
                    const std::filesystem::path dest_folder = Utf8ToPath(target_dir);
                    std::filesystem::create_directories(dest_folder, ec);

                    // Avoid clobbering existing file before verification succeeds
                    std::filesystem::path dest_file = dest_folder / Utf8ToPath(final_name);
                    if (!item.matched_local_path.empty() &&
                        dest_file == Utf8ToPath(item.matched_local_path)) {
                        const std::string stem = PathToUtf8(dest_file.stem()) + "_updated";
                        dest_file = dest_folder / Utf8ToPath(stem + PathToUtf8(dest_file.extension()));
                    }

                    std::filesystem::copy_file(ready_rom, dest_file,
                                               std::filesystem::copy_options::overwrite_existing, ec);
                    const std::uint64_t written_size = std::filesystem::file_size(dest_file, ec);
                    if (ec || written_size != expected_size || written_size == 0) {
                        std::filesystem::remove(dest_file, ec);
                        result_msg = "File verification failed after copy";
                    } else {
                        // Safe deletion of old ROM ONLY AFTER verification succeeds
                        if (!item.matched_local_path.empty()) {
                            const auto old_p = Utf8ToPath(item.matched_local_path);
                            if (old_p != dest_file) {
                                std::filesystem::remove(old_p, ec);
                            }
                        }
                        final_dest_utf8 = PathToUtf8(dest_file);
                        UpsertInstalledIndex(
                            QtInstalledRecord{
                                .path = final_dest_utf8,
                                .game_id = item.game_id,
                                .translation_release_id = item.translation_release_id,
                                .version = !item.translation_version.empty() ? item.translation_version
                                                                             : item.catalog_version,
                                .translation_build = item.translation_build,
                                .is_rus = use_translation || item.has_rus,
                            },
                            item.matched_local_path);
                        success = true;
                        result_msg = "Installed successfully";
                    }
                }
            }
            std::filesystem::remove_all(temp_dir, ec);
        } catch (...) {
            result_msg = "Unexpected installation error";
        }

        if (!closed_flag->load() && self) {
            QMetaObject::invokeMethod(
                self,
                [self, closed_flag, success, result_msg]() {
                    if (closed_flag->load() || !self) {
                        return;
                    }
                    self->is_downloading.store(false);
                    self->progress_bar->setVisible(false);
                    self->cancel_btn->setVisible(false);
                    self->refresh_btn->setEnabled(true);
                    self->status_label->setText(QString::fromUtf8(result_msg.c_str()));
                    if (success) {
                        emit self->LibraryChanged();
                        self->StartCatalogLoad();
                    } else {
                        self->UpdateActionButtonState();
                    }
                },
                Qt::QueuedConnection);
        }
    }).detach();
}

void SgwStoreDialog::OnCancelClicked() {
    if (download_cancelled) {
        download_cancelled->store(true);
    }
}
