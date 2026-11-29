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
#include <mutex>
#include <optional>
#include <set>
#include <string>
#include <thread>
#include <unordered_map>
#include <vector>

#ifdef _WIN32
#include <windows.h>
#include <winhttp.h>
#endif

#include <QAbstractItemView>
#include <QByteArray>
#include <QCryptographicHash>
#include <QDir>
#include <QFileDialog>
#include <QFileInfo>
#include <QHBoxLayout>
#include <QHeaderView>
#include <QIcon>
#include <QImage>
#include <QLabel>
#include <QLineEdit>
#include <QMessageBox>
#include <QMetaObject>
#include <QPointer>
#include <QProcess>
#include <QProgressBar>
#include <QPushButton>
#include <QRegularExpression>
#include <QTabBar>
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

constexpr const char* LIBRETRO_3DS_URL =
    "https://thumbnails.libretro.com/Nintendo%20-%20Nintendo%203DS/Named_Boxarts/";
constexpr const char* LIBRETRO_NEW_3DS_URL =
    "https://thumbnails.libretro.com/Nintendo%20-%20New%20Nintendo%203DS/Named_Boxarts/";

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

std::string NormalizeRegionCode(const std::string& raw) {
    const std::string u = QString::fromUtf8(raw.c_str()).trimmed().toUpper().toStdString();
    if (u.empty() || u == "NULL") {
        return {};
    }
    if (u == "US" || u == "USA" || u == "U" || u.find("USA") != std::string::npos) {
        return "US";
    }
    if (u == "EU" || u == "EUR" || u == "EUROPE" || u == "E" || u.find("EUROPE") != std::string::npos) {
        return "EU";
    }
    if (u == "JP" || u == "JPN" || u == "JAPAN" || u == "J" || u.find("JAPAN") != std::string::npos) {
        return "JP";
    }
    if (u == "WW" || u == "WORLD" || u == "W" || u.find("WORLD") != std::string::npos) {
        return "WW";
    }
    if (u == "RU" || u == "RUS" || u == "RUSSIA" || u.find("RUSSIA") != std::string::npos) {
        return "RU";
    }
    if (u == "KR" || u == "KOR" || u == "KOREA" || u.find("KOREA") != std::string::npos) {
        return "KR";
    }
    if (u == "TW" || u == "TWN" || u == "TAIWAN" || u.find("TAIWAN") != std::string::npos) {
        return "TW";
    }
    if (u == "AU" || u == "AUS" || u == "AUSTRALIA" || u.find("AUSTRALIA") != std::string::npos) {
        return "AU";
    }
    return u;
}

std::vector<std::string> SplitRegionTokens(const std::string& regions_str) {
    std::vector<std::string> out;
    if (regions_str.empty()) {
        return out;
    }
    const QString q = QString::fromUtf8(regions_str.c_str());
    static const QRegularExpression split_rx(QStringLiteral("[,/|]+"));
    const QStringList parts = q.split(split_rx, Qt::SkipEmptyParts);
    for (const QString& part : parts) {
        const std::string norm = NormalizeRegionCode(part.toStdString());
        if (!norm.empty() && std::find(out.begin(), out.end(), norm) == out.end()) {
            out.push_back(norm);
        }
    }
    return out;
}

std::vector<std::string> ExtractRegionsFromText(const std::string& text) {
    std::vector<std::string> out;
    if (text.empty()) {
        return out;
    }
    const QString q = QString::fromUtf8(text.c_str());
    static const QRegularExpression tag_rx(QStringLiteral("[\\[\\(]([^\\]\\)]+)[\\]\\)]"));
    auto it = tag_rx.globalMatch(q);
    while (it.hasNext()) {
        const QString inner = it.next().captured(1);
        static const QRegularExpression tok_rx(QStringLiteral("[A-Za-z]+"));
        auto tok_it = tok_rx.globalMatch(inner);
        while (tok_it.hasNext()) {
            const std::string upper = tok_it.next().captured(0).toUpper().toStdString();
            if (upper == "US" || upper == "USA" || upper == "U") {
                if (std::find(out.begin(), out.end(), "US") == out.end()) out.push_back("US");
            } else if (upper == "EU" || upper == "EUR" || upper == "EUROPE" || upper == "E") {
                if (std::find(out.begin(), out.end(), "EU") == out.end()) out.push_back("EU");
            } else if (upper == "JP" || upper == "JPN" || upper == "JAPAN" || upper == "J") {
                if (std::find(out.begin(), out.end(), "JP") == out.end()) out.push_back("JP");
            } else if (upper == "WW" || upper == "WORLD" || upper == "W") {
                if (std::find(out.begin(), out.end(), "WW") == out.end()) out.push_back("WW");
            } else if (upper == "RU" || upper == "RUSSIA") {
                if (std::find(out.begin(), out.end(), "RU") == out.end()) out.push_back("RU");
            } else if (upper == "KR" || upper == "KOR" || upper == "KOREA") {
                if (std::find(out.begin(), out.end(), "KR") == out.end()) out.push_back("KR");
            } else if (upper == "TW" || upper == "TWN" || upper == "TAIWAN") {
                if (std::find(out.begin(), out.end(), "TW") == out.end()) out.push_back("TW");
            } else if (upper == "AU" || upper == "AUS" || upper == "AUSTRALIA") {
                if (std::find(out.begin(), out.end(), "AU") == out.end()) out.push_back("AU");
            }
        }
    }
    return out;
}

std::string ExtractRegionsString(const nlohmann::json& obj, const std::string& final_title) {
    std::vector<std::string> regs;
    if (obj.is_object() && obj.contains("regions") && obj["regions"].is_array()) {
        for (const auto& item : obj["regions"]) {
            if (item.is_string()) {
                const std::string r = TrimAscii(item.get<std::string>());
                if (!r.empty() && ToLowerAscii(r) != "null") {
                    if (std::find(regs.begin(), regs.end(), r) == regs.end()) {
                        regs.push_back(r);
                    }
                }
            }
        }
    }
    if (regs.empty() && obj.is_object()) {
        const std::string label = SafeJsonString(obj, "regionLabel");
        for (const auto& r : SplitRegionTokens(label)) {
            if (std::find(regs.begin(), regs.end(), r) == regs.end()) {
                regs.push_back(r);
            }
        }
    }
    if (regs.empty() && !final_title.empty()) {
        static const QRegularExpression rx(
            QStringLiteral("\\[([A-Za-z]{2,4}(?:[,/][A-Za-z]{2,4})*)\\]"));
        auto it = rx.globalMatch(QString::fromUtf8(final_title.c_str()));
        while (it.hasNext()) {
            const QStringList parts = it.next().captured(1).split(QRegularExpression(QStringLiteral("[,/]")), Qt::SkipEmptyParts);
            for (const QString& p : parts) {
                const QString tag = p.trimmed().toUpper();
                if (tag == QLatin1String("EU") || tag == QLatin1String("EUR") ||
                    tag == QLatin1String("US") || tag == QLatin1String("USA") ||
                    tag == QLatin1String("JP") || tag == QLatin1String("JPN") ||
                    tag == QLatin1String("WW") || tag == QLatin1String("AU") ||
                    tag == QLatin1String("KR") || tag == QLatin1String("TW") ||
                    tag == QLatin1String("RU") || tag == QLatin1String("RUS") ||
                    tag == QLatin1String("UK") || tag == QLatin1String("FR") ||
                    tag == QLatin1String("DE") || tag == QLatin1String("ES") ||
                    tag == QLatin1String("IT")) {
                    const std::string s = tag.toStdString();
                    if (std::find(regs.begin(), regs.end(), s) == regs.end()) {
                        regs.push_back(s);
                    }
                }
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

std::string NormalizeSerialForMatch(const std::string& raw) {
    QString s = QString::fromUtf8(raw.c_str()).trimmed().toUpper();
    if (s.startsWith(QStringLiteral("0X"))) {
        s.remove(0, 2);
    }
    s.remove(QLatin1Char('-'));
    s.remove(QLatin1Char(' '));
    return s.toStdString();
}

std::string ExtractCoverUrl(const nlohmann::json& obj) {
    for (const char* key : {"cover", "coverUrl", "boxArtUrl"}) {
        const std::string raw = SafeJsonString(obj, key);
        if (!raw.empty()) {
            if (ToLowerAscii(raw).rfind("http://", 0) == 0 ||
                ToLowerAscii(raw).rfind("https://", 0) == 0) {
                return raw;
            }
            const std::string path = raw[0] == '/' ? raw : ("/" + raw);
            return std::string("https://") + SGW_HOSTS[0] + path;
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
            name.contains(QStringLiteral("Перевод"), Qt::CaseInsensitive) ||
            name.contains(QStringLiteral("Озвучка"), Qt::CaseInsensitive) ||
            desc.contains(QStringLiteral("STORM"), Qt::CaseInsensitive)) {
            out.has_rus_mod = true;
        }
        if (desc.isEmpty()) {
            continue;
        }
        const bool priority = desc.contains(QStringLiteral("Перевод"), Qt::CaseInsensitive) ||
                              desc.contains(QStringLiteral("Озвучка"), Qt::CaseInsensitive) ||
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
        QStringLiteral("^(?:перевод|озвучка|локализация|русификатор)\\s*:\\s*"),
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

bool Is3dsPlatformName(const std::string& platform) {
    const std::string lower = ToLowerAscii(TrimAscii(platform));
    return (lower == "nintendo 3ds" || lower == "new nintendo 3ds" ||
            (lower.find("3ds") != std::string::npos && lower.find("android") == std::string::npos));
}

std::string NormalizeTitleForMatch(std::string raw) {
    const auto dot = raw.find_last_of('.');
    if (dot != std::string::npos) {
        const std::string ext = ToLowerAscii(raw.substr(dot));
        for (const char* p_ext : PLAYABLE_EXTS) {
            if (ext == p_ext || ext == ".zip" || ext == ".7z" || ext == ".rar") {
                raw.erase(dot);
                break;
            }
        }
    }
    // Strip (...) and [...]
    QString q = QString::fromUtf8(raw.c_str());
    static const QRegularExpression tag_rx(QStringLiteral("\\([^)]*\\)|\\[[^\\]]*\\]"));
    q.replace(tag_rx, QStringLiteral(" "));
    // Strip explicit version tokens like v1.4, ver 1.4, rev 1
    static const QRegularExpression explicit_ver_rx(
        QStringLiteral("(?:^|[\\s._\\-\\[\\(])(?:v|ver|rev|build)[\\s._-]*\\d+(?:\\.\\d+)*"),
        QRegularExpression::CaseInsensitiveOption);
    q.replace(explicit_ver_rx, QStringLiteral(" "));

    // NFKD + strip combining accents
    const QString decomposed = q.normalized(QString::NormalizationForm_KD);
    QString ascii_clean;
    ascii_clean.reserve(decomposed.size());
    for (const QChar ch : decomposed) {
        if (ch.isMark()) {
            continue;
        }
        if (ch == QLatin1Char('&')) {
            ascii_clean.append(QStringLiteral(" and "));
        } else if (ch.isLetterOrNumber()) {
            ascii_clean.append(ch.toLower());
        } else {
            ascii_clean.append(QLatin1Char(' '));
        }
    }
    std::string out = ascii_clean.simplified().toStdString();
    if (out.rfind("the ", 0) == 0 && out.size() > 6) {
        out = out.substr(4);
    }
    return out;
}

bool HasRusHint(const std::string& filename) {
    const QString q = QString::fromUtf8(filename.c_str());
    static const QRegularExpression tag_rx(
        QStringLiteral("(?:^|[\\s._\\-\\[\\(\\{+,/])(?:rus|ru|russian|rusub|m\\.?\\s*rus|перевод|русификатор|storm[\\s._-]*team)(?:$|[\\s._\\-\\]\\)\\}+,/])"),
        QRegularExpression::CaseInsensitiveOption);
    static const QRegularExpression cyr_rx(QStringLiteral("[\\x{0400}-\\x{04FF}]"));
    return tag_rx.match(q).hasMatch() || cyr_rx.match(q).hasMatch();
}

std::string ExtractVersionFromName(const std::string& filename) {
    const QString q = QString::fromUtf8(filename.c_str());
    static const QRegularExpression tr_ver_rx(
        QStringLiteral("(?:^|[\\s._\\-\\[\\(])(?:rus|ru|russian|rusub|перевод|русификатор|storm[\\s._-]*team)(?:\\s*[\\]\\)]\\s*[\\(\\[]?)?[\\s._-]*(?:v|ver|rev)?[\\s._-]*(\\d+\\.\\d+(?:\\.\\d+)*)(?:$|[\\s._\\-\\]\\)])"),
        QRegularExpression::CaseInsensitiveOption);
    static const QRegularExpression explicit_rx(
        QStringLiteral("(?:^|[\\s._\\-\\[\\(])(?:v|ver|rev)[\\s._-]*(\\d+(?:\\.\\d+)*)"),
        QRegularExpression::CaseInsensitiveOption);
    static const QRegularExpression paren_dotted_rx(
        QStringLiteral("[\\(\\[]\\s*(\\d+\\.\\d+(?:\\.\\d+)*)\\s*[\\)\\]]"));
    static const QRegularExpression dotted_rx(
        QStringLiteral("(?:^|[\\s._\\-\\[\\(])(\\d+\\.\\d+(?:\\.\\d+)*)(?:$|[\\s._\\-\\]\\)])"));

    for (const QRegularExpression* rx : {&tr_ver_rx, &explicit_rx, &paren_dotted_rx, &dotted_rx}) {
        const auto m = rx->match(q);
        if (m.hasMatch()) {
            const std::string tok = CleanVersion(m.captured(1).toStdString());
            if (!tok.empty()) {
                return tok;
            }
        }
    }
    return {};
}

int ExtractBuildFromName(const std::string& filename) {
    const QString q = QString::fromUtf8(filename.c_str());
    static const QRegularExpression rx(QStringLiteral("\\bb(?:uild)?\\s*(\\d+)\\b"),
                                       QRegularExpression::CaseInsensitiveOption);
    const auto m = rx.match(q);
    if (m.hasMatch()) {
        bool ok = false;
        const int val = m.captured(1).toInt(&ok);
        return ok ? val : 0;
    }
    return 0;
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
    std::string translation_version;
    int translation_build = 0;
    std::vector<std::string> regions;
    std::string platform_name;
    bool is_translated = false;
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
            rec.version = CleanVersion(obj.value("version", ""));
            rec.translation_version = CleanVersion(obj.value("translation_version", ""));
            rec.translation_build = obj.value("translation_build", 0);
            rec.platform_name = obj.value("platform_name", "");
            if (obj.contains("regions")) {
                if (obj["regions"].is_array()) {
                    for (const auto& item : obj["regions"]) {
                        if (item.is_string()) {
                            const std::string norm = NormalizeRegionCode(item.get<std::string>());
                            if (!norm.empty() && std::find(rec.regions.begin(), rec.regions.end(), norm) == rec.regions.end()) {
                                rec.regions.push_back(norm);
                            }
                        }
                    }
                } else if (obj["regions"].is_string()) {
                    rec.regions = SplitRegionTokens(obj["regions"].get<std::string>());
                }
            }
            rec.is_rus = obj.value("is_rus", false);
            rec.is_translated = obj.value("is_translated", rec.is_rus);
            rec.is_rus = rec.is_rus || rec.is_translated;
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
                {"translation_version", r.translation_version},
                {"translation_build", r.translation_build},
                {"regions", r.regions},
                {"platform_name", r.platform_name},
                {"is_translated", r.is_translated},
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
    int build = 0;
    std::string serial_id;
    std::string code_name;
    std::vector<std::string> regions;
    bool has_new_3ds_hint = false;
    bool has_old_3ds_hint = false;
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
            rom.build = ExtractBuildFromName(rom.filename);
            rom.is_rus = HasRusHint(rom.filename);
            rom.regions = ExtractRegionsFromText(rom.filename);
            rom.code_name = ExtractCodeNameString(nlohmann::json{}, rom.filename);
            rom.serial_id = ExtractSerialIdString(nlohmann::json{}, rom.filename);

            const std::string lower_fn = ToLowerAscii(rom.filename);
            rom.has_new_3ds_hint = lower_fn.find("new nintendo 3ds") != std::string::npos ||
                                   lower_fn.find("new 3ds") != std::string::npos ||
                                   rom.code_name.rfind("KTR-", 0) == 0;
            rom.has_old_3ds_hint = !rom.has_new_3ds_hint && (rom.code_name.rfind("CTR-", 0) == 0);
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
std::optional<std::string> WinHttpFetchUrl(const std::string& full_url,
                                           const wchar_t* accept_hdr,
                                           const wchar_t* user_agent,
                                           int timeout_ms = 30000) {
    const QUrl parsed_url = QUrl::fromUserInput(QString::fromUtf8(full_url.c_str()));
    const QString encoded_url =
        parsed_url.isValid() ? QString::fromLatin1(parsed_url.toEncoded())
                             : QString::fromUtf8(full_url.c_str());
    const std::wstring wurl = encoded_url.toStdWString();
    URL_COMPONENTS uc{};
    uc.dwStructSize = sizeof(uc);
    wchar_t host_buf[256]{};
    wchar_t path_buf[4096]{};
    uc.lpszHostName = host_buf;
    uc.dwHostNameLength = 255;
    uc.lpszUrlPath = path_buf;
    uc.dwUrlPathLength = 4095;
    if (!WinHttpCrackUrl(wurl.c_str(), static_cast<DWORD>(wurl.size()), 0, &uc)) {
        return std::nullopt;
    }

    HINTERNET hSession = WinHttpOpen(user_agent, WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY,
                                     WINHTTP_NO_PROXY_NAME, WINHTTP_NO_PROXY_BYPASS, 0);
    if (!hSession) {
        return std::nullopt;
    }
    WinHttpSetTimeouts(hSession, 10000, 10000, timeout_ms, timeout_ms);
    HINTERNET hConnect = WinHttpConnect(hSession, uc.lpszHostName, uc.nPort, 0);
    if (!hConnect) {
        WinHttpCloseHandle(hSession);
        return std::nullopt;
    }
    const DWORD flags = (uc.nScheme == INTERNET_SCHEME_HTTPS) ? WINHTTP_FLAG_SECURE : 0;
    HINTERNET hRequest = WinHttpOpenRequest(hConnect, L"GET", uc.lpszUrlPath, nullptr,
                                            WINHTTP_NO_REFERER, WINHTTP_DEFAULT_ACCEPT_TYPES, flags);
    if (!hRequest) {
        WinHttpCloseHandle(hConnect);
        WinHttpCloseHandle(hSession);
        return std::nullopt;
    }
    DWORD redir = WINHTTP_OPTION_REDIRECT_POLICY_ALWAYS;
    WinHttpSetOption(hRequest, WINHTTP_OPTION_REDIRECT_POLICY, &redir, sizeof(redir));

    const std::wstring hdr = std::wstring(L"Accept: ") + accept_hdr + L"\r\nUser-Agent: " + user_agent + L"\r\n";
    BOOL ok = WinHttpSendRequest(hRequest, hdr.c_str(), static_cast<DWORD>(hdr.size()),
                                 WINHTTP_NO_REQUEST_DATA, 0, 0, 0);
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

std::string DecodeHeaderFileName(const QString& raw) {
    QString trimmed = raw.trimmed();
    if (trimmed.startsWith(QLatin1Char('"')) && trimmed.endsWith(QLatin1Char('"')) && trimmed.size() >= 2) {
        trimmed = trimmed.mid(1, trimmed.size() - 2);
    }
    if (trimmed.contains(QLatin1Char('%'))) {
        trimmed.replace(QLatin1Char('+'), QStringLiteral("%2B"));
        trimmed = QUrl::fromPercentEncoding(trimmed.toUtf8());
    }
    const int fwd = trimmed.lastIndexOf(QLatin1Char('/'));
    const int bwd = trimmed.lastIndexOf(QLatin1Char('\\'));
    const int cut = std::max(fwd, bwd);
    if (cut >= 0) {
        trimmed = trimmed.mid(cut + 1);
    }
    return trimmed.trimmed().toStdString();
}

std::string ParseContentDispositionName(const QString& cd) {
    if (cd.isEmpty()) {
        return {};
    }
    static const QRegularExpression ext_rx(
        QStringLiteral("filename\\*\\s*=\\s*(?:[A-Za-z0-9_-]+)?''([^;\\r\\n]+)"),
        QRegularExpression::CaseInsensitiveOption);
    const auto em = ext_rx.match(cd);
    if (em.hasMatch()) {
        const std::string dec = DecodeHeaderFileName(em.captured(1));
        if (!dec.empty()) {
            return dec;
        }
    }
    static const QRegularExpression quoted_rx(
        QStringLiteral("filename\\s*=\\s*\"([^\"]+)\""),
        QRegularExpression::CaseInsensitiveOption);
    const auto qm = quoted_rx.match(cd);
    if (qm.hasMatch()) {
        const std::string dec = DecodeHeaderFileName(qm.captured(1));
        if (!dec.empty()) {
            return dec;
        }
    }
    static const QRegularExpression plain_rx(
        QStringLiteral("filename\\s*=\\s*([^;\\r\\n\"]+)"),
        QRegularExpression::CaseInsensitiveOption);
    const auto pm = plain_rx.match(cd);
    if (pm.hasMatch()) {
        const std::string dec = DecodeHeaderFileName(pm.captured(1));
        if (!dec.empty()) {
            return dec;
        }
    }
    return {};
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
    wchar_t path_buf[4096]{};
    uc.lpszHostName = host_buf;
    uc.dwHostNameLength = 255;
    uc.lpszUrlPath = path_buf;
    uc.dwUrlPathLength = 4095;
    if (!WinHttpCrackUrl(wurl.c_str(), static_cast<DWORD>(wurl.size()), 0, &uc)) {
        out_error_detail = "Invalid URL";
        return false;
    }

    HINTERNET hSession = WinHttpOpen(L"STORM-3DS-Client/1.14.0", WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY,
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

    const wchar_t* hdr = L"User-Agent: STORM-3DS-Client/1.14.0\r\nAccept: */*\r\n";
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

    std::uint64_t total_bytes = 0;
    wchar_t len_buf[64]{};
    DWORD len_sz = sizeof(len_buf);
    if (WinHttpQueryHeaders(hRequest, WINHTTP_QUERY_CONTENT_LENGTH, WINHTTP_HEADER_NAME_BY_INDEX, len_buf,
                            &len_sz, WINHTTP_NO_HEADER_INDEX)) {
        total_bytes = std::wcstoull(len_buf, nullptr, 10);
    }

    wchar_t xfn_buf[512]{};
    DWORD xfn_sz = sizeof(xfn_buf);
    if (WinHttpQueryHeaders(hRequest, WINHTTP_QUERY_CUSTOM, L"X-Filename", xfn_buf, &xfn_sz,
                            WINHTTP_NO_HEADER_INDEX)) {
        const std::string dec = DecodeHeaderFileName(QString::fromWCharArray(xfn_buf));
        if (!dec.empty()) {
            suggested_name = dec;
        }
    }

    if (suggested_name.empty()) {
        wchar_t cd_buf[512]{};
        DWORD cd_sz = sizeof(cd_buf);
        if (WinHttpQueryHeaders(hRequest, WINHTTP_QUERY_CONTENT_DISPOSITION, WINHTTP_HEADER_NAME_BY_INDEX, cd_buf,
                                &cd_sz, WINHTTP_NO_HEADER_INDEX)) {
            const std::string parsed_cd = ParseContentDispositionName(QString::fromWCharArray(cd_buf));
            if (!parsed_cd.empty()) {
                suggested_name = parsed_cd;
            }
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
        const std::string full_url = std::string("https://") + host + path;
        if (auto res = WinHttpFetchUrl(full_url, L"application/json", L"STORM-3DS-Client/1.14.0")) {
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

std::string SanitizeFileName(const std::string& raw, const std::string& fallback_name) {
    QString q = QString::fromUtf8(raw.c_str()).trimmed();
    const int fwd = q.lastIndexOf(QLatin1Char('/'));
    const int bwd = q.lastIndexOf(QLatin1Char('\\'));
    const int cut = std::max(fwd, bwd);
    if (cut >= 0) {
        q = q.mid(cut + 1).trimmed();
    }
    static const QRegularExpression bad_chars(QStringLiteral("[<>:\"/\\\\|?*\\x00-\\x1F]"));
    q.replace(bad_chars, QStringLiteral("_"));
    q = q.trimmed();
    if (q.isEmpty() || q == QLatin1String(".") || q == QLatin1String("..")) {
        q = QString::fromUtf8(fallback_name.c_str()).trimmed();
        q.replace(bad_chars, QStringLiteral("_"));
        q = q.trimmed();
    }
    if (q.isEmpty()) {
        return "game.cci";
    }
    return q.toStdString();
}

// ============================================================================
// Region-Aware Libretro BoxArt Cache & Resolver
// ============================================================================

std::filesystem::path CoversCacheDir() {
    std::string base = FileUtil::GetUserPath(FileUtil::UserPath::CacheDir);
    if (base.empty()) {
        return std::filesystem::temp_directory_path() / "storm3ds_sgw_covers";
    }
    return Utf8ToPath(base) / "sgw_covers";
}

std::string NormalizeBoxArtTitle(const QString& raw) {
    QString s = raw;
    static const QRegularExpression tag_rx(QStringLiteral("\\([^)]*\\)|\\[[^\\]]*\\]"));
    s.replace(tag_rx, QStringLiteral(" "));
    s = s.normalized(QString::NormalizationForm_D);
    QString clean;
    clean.reserve(s.size());
    for (const QChar ch : s) {
        if (ch.isMark()) {
            continue;
        }
        if (ch == QLatin1Char('&')) {
            clean.append(QStringLiteral(" and "));
        } else if (ch == QLatin1Char('\'')) {
            continue;
        } else if (ch.unicode() < 128 && ch.isLetterOrNumber()) {
            clean.append(ch.toLower());
        } else if (ch.isLetterOrNumber()) {
            clean.append(ch.toLower());
        } else {
            clean.append(QLatin1Char(' '));
        }
    }
    return clean.simplified().toStdString();
}

std::vector<std::string> SplitWords(const std::string& norm) {
    std::vector<std::string> out;
    std::string cur;
    for (char ch : norm) {
        if (ch == ' ') {
            if (!cur.empty()) {
                out.push_back(cur);
                cur.clear();
            }
        } else {
            cur.push_back(ch);
        }
    }
    if (!cur.empty()) {
        out.push_back(cur);
    }
    std::sort(out.begin(), out.end());
    out.erase(std::unique(out.begin(), out.end()), out.end());
    return out;
}

struct LibretroEntry {
    std::string full_url;
    std::string decoded_lower;
    std::string normalized;
    std::vector<std::string> tokens;
    std::string region_tag;
    int region_score = 0;
    bool is_new_3ds = false;
};

struct LibretroIndexStore {
    std::mutex mu;
    bool loaded = false;
    std::chrono::steady_clock::time_point last_failure{};
    bool has_failed = false;
    std::vector<LibretroEntry> entries;
    std::unordered_map<std::string, std::vector<std::size_t>> exact_multi;

    void ParseContent(const std::string& raw) {
        entries.clear();
        exact_multi.clear();

        std::size_t pos = 0;
        while (pos < raw.size()) {
            std::size_t nl = raw.find('\n', pos);
            if (nl == std::string::npos) {
                nl = raw.size();
            }
            std::string line = TrimAscii(raw.substr(pos, nl - pos));
            pos = nl + 1;
            if (line.empty()) {
                continue;
            }
            const std::size_t tab = line.find('\t');
            std::string prefix = "3DS";
            std::string encoded = line;
            if (tab != std::string::npos) {
                prefix = line.substr(0, tab);
                encoded = line.substr(tab + 1);
            }
            const bool is_new = (prefix == "NEW_3DS");
            const std::string base_url = is_new ? LIBRETRO_NEW_3DS_URL : LIBRETRO_3DS_URL;

            QString url_href = QString::fromUtf8(encoded.c_str());
            url_href.replace(QStringLiteral("&amp;"), QStringLiteral("%26"));
            const QString decoded_q = QUrl::fromPercentEncoding(url_href.toUtf8());
            const QString dec_lower = decoded_q.toLower();

            int rscore = 0;
            std::string rtag;
            if (dec_lower.contains(QStringLiteral("(usa, europe"))) {
                rscore = 5;
                rtag = "USA";
            } else if (dec_lower.contains(QStringLiteral("(usa"))) {
                rscore = 4;
                rtag = "USA";
            } else if (dec_lower.contains(QStringLiteral("(world"))) {
                rscore = 3;
                rtag = "WORLD";
            } else if (dec_lower.contains(QStringLiteral("(europe"))) {
                rscore = 2;
                rtag = "EUROPE";
            } else if (dec_lower.contains(QStringLiteral("(japan"))) {
                rscore = 1;
                rtag = "JAPAN";
            } else if (dec_lower.contains(QStringLiteral("(russia"))) {
                rscore = 1;
                rtag = "RUSSIA";
            } else if (dec_lower.contains(QStringLiteral("(korea"))) {
                rscore = 1;
                rtag = "KOREA";
            } else if (dec_lower.contains(QStringLiteral("(taiwan"))) {
                rscore = 1;
                rtag = "TAIWAN";
            } else if (dec_lower.contains(QStringLiteral("(australia"))) {
                rscore = 1;
                rtag = "AUSTRALIA";
            }

            QString clean_name = decoded_q;
            if (clean_name.endsWith(QStringLiteral(".png"), Qt::CaseInsensitive)) {
                clean_name.chop(4);
            }
            const int p_idx = clean_name.indexOf(QStringLiteral(" ("));
            if (p_idx >= 0) {
                clean_name = clean_name.left(p_idx);
            }
            const int b_idx = clean_name.indexOf(QStringLiteral(" ["));
            if (b_idx >= 0) {
                clean_name = clean_name.left(b_idx);
            }

            const std::string norm = NormalizeBoxArtTitle(clean_name);
            if (norm.empty()) {
                continue;
            }
            LibretroEntry e;
            e.full_url = base_url + url_href.toStdString();
            e.decoded_lower = dec_lower.toStdString();
            e.normalized = norm;
            e.tokens = SplitWords(norm);
            e.region_tag = rtag;
            e.region_score = rscore;
            e.is_new_3ds = is_new;

            const std::size_t idx = entries.size();
            entries.push_back(std::move(e));
            exact_multi[norm].push_back(idx);
        }
        loaded = true;
    }

    bool EnsureLoaded() {
        std::lock_guard<std::mutex> lock(mu);
        if (loaded) {
            return !entries.empty();
        }
        const std::filesystem::path dir = CoversCacheDir();
        std::error_code ec;
        std::filesystem::create_directories(dir, ec);
        const std::filesystem::path index_file = dir / "named_boxarts_3ds_index_v1.txt";

        bool disk_fresh = false;
        if (std::filesystem::is_regular_file(index_file, ec) &&
            std::filesystem::file_size(index_file, ec) > 512) {
            const auto ftime = std::filesystem::last_write_time(index_file, ec);
            const auto now_ft = std::filesystem::file_time_type::clock::now();
            if (!ec && (now_ft - ftime) < std::chrono::hours(24 * 30)) {
                disk_fresh = true;
            }
            std::ifstream in(index_file, std::ios::binary);
            if (in.is_open()) {
                std::string raw((std::istreambuf_iterator<char>(in)), std::istreambuf_iterator<char>());
                ParseContent(raw);
                if (disk_fresh && !entries.empty()) {
                    return true;
                }
            }
        }

        const auto now = std::chrono::steady_clock::now();
        if (has_failed && (now - last_failure) < std::chrono::minutes(10)) {
            return !entries.empty();
        }

#ifdef _WIN32
        auto scrape_dir = [](const char* url, const char* prefix, std::string& out_lines) -> int {
            const auto html_opt = WinHttpFetchUrl(
                url,
                L"text/html,*/*",
                L"Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36",
                45000);
            if (!html_opt) {
                return 0;
            }
            int count = 0;
            const QString qhtml = QString::fromUtf8(html_opt->c_str());
            static const QRegularExpression href_rx(
                QStringLiteral("href=\"([^\"]+\\.png)\""),
                QRegularExpression::CaseInsensitiveOption);
            auto it = href_rx.globalMatch(qhtml);
            while (it.hasNext()) {
                const QString href = it.next().captured(1);
                if (href.contains(QStringLiteral("/..")) || href.startsWith(QLatin1Char('/'))) {
                    continue;
                }
                out_lines += prefix;
                out_lines.push_back('\t');
                out_lines += href.toStdString();
                out_lines.push_back('\n');
                ++count;
            }
            return count;
        };

        std::string combined;
        const int c3ds = scrape_dir(LIBRETRO_3DS_URL, "3DS", combined);
        const int cnew = scrape_dir(LIBRETRO_NEW_3DS_URL, "NEW_3DS", combined);
        if (c3ds + cnew > 100 && !combined.empty()) {
            const std::filesystem::path tmp = dir / "named_boxarts_3ds_index_v1.tmp";
            {
                std::ofstream out(tmp, std::ios::binary | std::ios::trunc);
                out.write(combined.data(), static_cast<std::streamsize>(combined.size()));
            }
            std::filesystem::remove(index_file, ec);
            std::filesystem::rename(tmp, index_file, ec);
            if (ec) {
                std::filesystem::copy_file(tmp, index_file,
                                           std::filesystem::copy_options::overwrite_existing, ec);
                std::filesystem::remove(tmp, ec);
            }
            ParseContent(combined);
            has_failed = false;
            return !entries.empty();
        }
#endif
        has_failed = true;
        last_failure = now;
        return !entries.empty();
    }
};

LibretroIndexStore& GetLibretroIndex() {
    static LibretroIndexStore store;
    return store;
}

std::vector<std::string> MapSgwRegionsToLibretro(const std::string& regions_str) {
    std::vector<std::string> mapped;
    for (const auto& norm : SplitRegionTokens(regions_str)) {
        std::string target;
        if (norm == "US") target = "USA";
        else if (norm == "EU") target = "EUROPE";
        else if (norm == "JP") target = "JAPAN";
        else if (norm == "WW") target = "WORLD";
        else if (norm == "RU") target = "RUSSIA";
        else if (norm == "KR") target = "KOREA";
        else if (norm == "TW") target = "TAIWAN";
        else if (norm == "AU") target = "AUSTRALIA";
        if (!target.empty() && std::find(mapped.begin(), mapped.end(), target) == mapped.end()) {
            mapped.push_back(target);
        }
    }
    return mapped;
}

int RegionMatchRank(const LibretroEntry& entry, const std::vector<std::string>& preferred) {
    if (preferred.empty()) {
        return 0;
    }
    for (std::size_t i = 0; i < preferred.size(); ++i) {
        const int priority = static_cast<int>(preferred.size() - i);
        const std::string& target = preferred[i];
        if (entry.region_tag == target) {
            return priority * 2;
        }
        const std::string target_lower = ToLowerAscii(target);
        if (entry.decoded_lower.find(target_lower) != std::string::npos) {
            return priority;
        }
    }
    return 0;
}

std::string ResolveLibretroCoverUrl(const std::string& title,
                                    const std::string& raw_title,
                                    bool is_new_3ds,
                                    const std::string& regions_str) {
    auto& store = GetLibretroIndex();
    if (!store.EnsureLoaded()) {
        return {};
    }

    const std::vector<std::string> preferred_regions = MapSgwRegionsToLibretro(regions_str);

    std::vector<QString> variants;
    auto push_variant = [&](const QString& v) {
        const QString t = v.trimmed();
        if (!t.isEmpty() && std::find(variants.begin(), variants.end(), t) == variants.end()) {
            variants.push_back(t);
        }
    };
    auto add_title_variants = [&](const std::string& src) {
        if (src.empty()) {
            return;
        }
        QString q = QString::fromUtf8(src.c_str());
        static const QRegularExpression tag_rx(QStringLiteral("\\[[^\\]]*\\]|\\([^)]*\\)"));
        QString stripped = q;
        stripped.replace(tag_rx, QStringLiteral(" "));
        stripped = stripped.simplified();
        if (!stripped.isEmpty()) {
            push_variant(stripped);
            if (stripped.startsWith(QStringLiteral("The "), Qt::CaseInsensitive)) {
                push_variant(stripped.mid(4) + QStringLiteral(", The"));
            }
            const int dash_pos = stripped.indexOf(QStringLiteral(" - "));
            if (dash_pos > 0) {
                push_variant(stripped.left(dash_pos));
            }
            if (stripped.contains(QStringLiteral(": "))) {
                QString alt = stripped;
                alt.replace(QStringLiteral(": "), QStringLiteral(" - "));
                push_variant(alt);
            }
        }
        push_variant(q);
    };
    add_title_variants(title);
    if (raw_title != title) {
        add_title_variants(raw_title);
    }

    std::lock_guard<std::mutex> lock(store.mu);
    // Pass 1: exact normalized lookup with platform + region ranking
    for (const QString& var : variants) {
        const std::string norm = NormalizeBoxArtTitle(var);
        if (norm.empty()) {
            continue;
        }
        const auto it = store.exact_multi.find(norm);
        if (it == store.exact_multi.end() || it->second.empty()) {
            continue;
        }
        std::size_t best_idx = it->second[0];
        for (std::size_t k = 1; k < it->second.size(); ++k) {
            const std::size_t cand_idx = it->second[k];
            const auto& a = store.entries[best_idx];
            const auto& b = store.entries[cand_idx];
            const int ar = RegionMatchRank(a, preferred_regions);
            const int br = RegionMatchRank(b, preferred_regions);
            if (br != ar) {
                if (br > ar) best_idx = cand_idx;
                continue;
            }
            const int ap = (a.is_new_3ds == is_new_3ds) ? 1 : 0;
            const int bp = (b.is_new_3ds == is_new_3ds) ? 1 : 0;
            if (bp != ap) {
                if (bp > ap) best_idx = cand_idx;
                continue;
            }
            if (b.region_score > a.region_score) {
                best_idx = cand_idx;
            }
        }
        return store.entries[best_idx].full_url;
    }

    // Pass 2: fuzzy token similarity (Jaccard + containment + platform/region bonus)
    std::optional<std::size_t> best_fuzzy;
    double best_score = 0.0;
    for (const QString& var : variants) {
        const std::string norm = NormalizeBoxArtTitle(var);
        if (norm.size() < 2) {
            continue;
        }
        const std::vector<std::string> tokens = SplitWords(norm);
        if (tokens.empty()) {
            continue;
        }
        for (std::size_t idx = 0; idx < store.entries.size(); ++idx) {
            const auto& entry = store.entries[idx];
            if (entry.tokens.empty()) {
                continue;
            }
            std::size_t inter = 0;
            std::size_t ti = 0;
            std::size_t ei = 0;
            while (ti < tokens.size() && ei < entry.tokens.size()) {
                if (tokens[ti] == entry.tokens[ei]) {
                    ++inter;
                    ++ti;
                    ++ei;
                } else if (tokens[ti] < entry.tokens[ei]) {
                    ++ti;
                } else {
                    ++ei;
                }
            }
            if (inter == 0) {
                continue;
            }
            const double union_sz = static_cast<double>(tokens.size() + entry.tokens.size() - inter);
            const double jaccard = static_cast<double>(inter) / union_sz;
            const double contain = static_cast<double>(inter) / static_cast<double>(std::min(tokens.size(), entry.tokens.size()));
            double score = jaccard * 0.72 + contain * 0.28;
            if (entry.normalized.rfind(norm, 0) == 0 || norm.rfind(entry.normalized, 0) == 0) {
                score += 0.08;
            }
            if (entry.is_new_3ds == is_new_3ds) {
                score += 0.05;
            }
            if (RegionMatchRank(entry, preferred_regions) > 0) {
                score += 0.04;
            }
            score += static_cast<double>(entry.region_score) * 0.005;
            if (score > best_score) {
                best_score = score;
                best_fuzzy = idx;
            }
        }
    }
    if (best_fuzzy && best_score >= 0.58) {
        return store.entries[*best_fuzzy].full_url;
    }
    return {};
}

std::filesystem::path CoverImageCachePath(const std::string& item_key) {
    const QByteArray hash = QCryptographicHash::hash(QByteArray::fromStdString(item_key), QCryptographicHash::Sha256).toHex();
    return CoversCacheDir() / "images" / (hash.toStdString() + ".img");
}

QImage LoadCoverImageForItem(const SgwQtStoreItem& item) {
    const std::filesystem::path img_path = CoverImageCachePath(item.key);
    std::error_code ec;
    if (std::filesystem::is_regular_file(img_path, ec) && std::filesystem::file_size(img_path, ec) > 32) {
        std::ifstream in(img_path, std::ios::binary);
        if (in.is_open()) {
            std::string bytes((std::istreambuf_iterator<char>(in)), std::istreambuf_iterator<char>());
            QImage img;
            if (img.loadFromData(reinterpret_cast<const uchar*>(bytes.data()), static_cast<int>(bytes.size()))) {
                return img.scaled(44, 44, Qt::KeepAspectRatio, Qt::SmoothTransformation);
            }
        }
    }

    auto try_download_image = [&](const std::string& url) -> std::optional<std::pair<QImage, std::string>> {
        if (url.empty()) {
            return std::nullopt;
        }
#ifdef _WIN32
        const auto bytes_opt = WinHttpFetchUrl(
            url,
            L"image/*,*/*",
            L"Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36",
            20000);
        if (!bytes_opt || bytes_opt->size() < 32) {
            return std::nullopt;
        }
        QImage img;
        if (img.loadFromData(reinterpret_cast<const uchar*>(bytes_opt->data()), static_cast<int>(bytes_opt->size()))) {
            return std::make_pair(img.scaled(44, 44, Qt::KeepAspectRatio, Qt::SmoothTransformation), *bytes_opt);
        }
#endif
        return std::nullopt;
    };

    std::optional<std::pair<QImage, std::string>> downloaded;
    if (!item.cover_url.empty()) {
        for (const auto& candidate : ExpandFallbackUrls({item.cover_url})) {
            downloaded = try_download_image(candidate);
            if (downloaded) {
                break;
            }
        }
    }
    if (!downloaded) {
        const std::string libretro_url =
            ResolveLibretroCoverUrl(item.title, item.raw_title, item.is_new_3ds, item.regions);
        if (!libretro_url.empty()) {
            downloaded = try_download_image(libretro_url);
        }
    }
    if (!downloaded) {
        return QImage();
    }

    std::filesystem::create_directories(img_path.parent_path(), ec);
    const std::filesystem::path tmp = img_path.string() + ".tmp";
    {
        std::ofstream out(tmp, std::ios::binary | std::ios::trunc);
        if (out.is_open()) {
            out.write(downloaded->second.data(), static_cast<std::streamsize>(downloaded->second.size()));
        }
    }
    std::filesystem::remove(img_path, ec);
    std::filesystem::rename(tmp, img_path, ec);
    if (ec) {
        std::filesystem::copy_file(tmp, img_path, std::filesystem::copy_options::overwrite_existing, ec);
        std::filesystem::remove(tmp, ec);
    }
    return downloaded->first;
}

} // namespace

SgwStoreDialog::SgwStoreDialog(QWidget* parent) : QDialog(parent) {
    setWindowTitle(tr("STORM GAMES WORLD - Nintendo 3DS & New 3DS"));
    resize(1240, 660);

    auto* root = new QVBoxLayout(this);
    root->setContentsMargins(14, 14, 14, 14);
    root->setSpacing(10);

    auto* top_row = new QHBoxLayout();
    search_edit = new QLineEdit(this);
    search_edit->setPlaceholderText(tr("Search Nintendo 3DS and New Nintendo 3DS games..."));
    refresh_btn = new QPushButton(tr("Refresh"), this);

    top_row->addWidget(search_edit, 1);
    top_row->addWidget(refresh_btn);
    root->addLayout(top_row);

    tab_bar = new QTabBar(this);
    tab_bar->setDrawBase(false);
    tab_bar->setExpanding(true);
    tab_bar->addTab(tr("Nintendo 3DS"));
    tab_bar->addTab(tr("New Nintendo 3DS"));
    tab_bar->addTab(tr("Translations"));
    tab_bar->addTab(tr("Updates (%1)").arg(0));
    root->addWidget(tab_bar);

    table = new QTableWidget(0, 11, this);
    table->setHorizontalHeaderLabels({
        tr("Title"),
        tr("Platform"),
        tr("Region"),
        tr("Version"),
        tr("Code Name"),
        tr("Title ID"),
        tr("Translator"),
        tr("Translation Version"),
        tr("Translation Type"),
        tr("Size"),
        tr("Library Status"),
    });
    table->setIconSize(QSize(44, 44));
    table->verticalHeader()->setDefaultSectionSize(52);
    table->setSelectionBehavior(QAbstractItemView::SelectRows);
    table->setSelectionMode(QAbstractItemView::SingleSelection);
    table->setEditTriggers(QAbstractItemView::NoEditTriggers);
    table->horizontalHeader()->setSectionResizeMode(0, QHeaderView::Stretch);
    for (int col = 1; col < 11; ++col) {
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
    connect(tab_bar, &QTabBar::currentChanged, this, &SgwStoreDialog::OnTabChanged);
    connect(refresh_btn, &QPushButton::clicked, this, &SgwStoreDialog::OnRefreshClicked);
    connect(action_btn, &QPushButton::clicked, this, &SgwStoreDialog::OnActionClicked);
    connect(cancel_btn, &QPushButton::clicked, this, &SgwStoreDialog::OnCancelClicked);
    connect(table, &QTableWidget::itemSelectionChanged, this, &SgwStoreDialog::OnSelectionChanged);
    connect(table, &QTableWidget::cellDoubleClicked, this, [this](int, int) { OnActionClicked(); });

    StartCatalogLoad();
}

SgwStoreDialog::~SgwStoreDialog() {
    if (cover_generation) {
        cover_generation->fetch_add(1);
    }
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
        "QLineEdit, QTableWidget { background-color: %3; color: %2; border: 1px solid %4; border-radius: 6px; padding: 5px; }"
        "QTabBar::tab { background-color: %3; color: %6; border: 1px solid %4; border-radius: 6px; padding: 7px 14px; margin-right: 6px; font-weight: bold; }"
        "QTabBar::tab:selected { background-color: %9; color: %8; border-color: %9; }"
        "QTabBar::tab:hover:!selected { border-color: %9; color: %2; }"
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

QString SgwStoreDialog::FormatTranslationType(const std::string& raw) const {
    const std::string up = ToLowerAscii(TrimAscii(raw));
    if (up == "text_and_textures" || up == "text_textures") {
        return tr("Text and Textures");
    }
    if (up == "text_only" || up == "text") {
        return tr("Text");
    }
    if (up == "text_and_voice") {
        return tr("Text and Voice");
    }
    if (up == "voice" || up == "voice_only") {
        return tr("Voice");
    }
    if (up == "full") {
        return tr("Full Translation");
    }
    if (up == "subtitles") {
        return tr("Subtitles");
    }
    return QString::fromUtf8(TrimAscii(raw).c_str());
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
                std::string cover_url;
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
                    const std::string gcover = ExtractCoverUrl(g);
                    std::string g_base_ver = CleanVersion(SafeJsonString(g, "gameVersion"));
                    if (g_base_ver.empty()) g_base_ver = CleanVersion(SafeJsonString(g, "version"));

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
                        if (tr.game_version.empty()) tr.game_version = g_base_ver;
                        tr.author = SafeJsonString(r, "author");
                        if (tr.author.empty()) tr.author = gmods.translator;
                        tr.tr_type = SafeJsonString(r, "translationType");
                        if (tr.tr_type.empty()) tr.tr_type = SafeJsonString(r, "type");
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
                        tr.cover_url = gcover;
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
                    item.catalog_version = CleanVersion(SafeJsonString(g, "gameVersion"));
                    if (item.catalog_version.empty()) {
                        item.catalog_version = CleanVersion(SafeJsonString(g, "version"));
                    }
                    item.code_name = ExtractCodeNameString(g, ftitle);
                    item.serial_id = ExtractSerialIdString(g, ftitle);
                    item.size_label = SafeJsonString(g, "size");
                    item.cover_url = ExtractCoverUrl(g);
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
                        if (!tr_it->second.tr_type.empty()) {
                            item.translation_type = tr_it->second.tr_type;
                        }
                        item.translation_progress = tr_it->second.progress;
                        item.translation_url = tr_it->second.file_url;
                        item.translation_file_name = tr_it->second.file_name;
                        if (item.size_label.empty()) item.size_label = tr_it->second.file_size;
                        if (item.catalog_version.empty()) item.catalog_version = tr_it->second.game_version;
                        if (item.cover_url.empty()) item.cover_url = tr_it->second.cover_url;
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
                err_msg = "connect_failed";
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
                    item.cover_url = tr.cover_url;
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

                // Match local library & check updates (strict 1-to-1 per local ROM)
                const auto local_roms = ScanLocalRoms();
                const auto tracked = LoadInstalledIndex();

                struct ItemMatchMeta {
                    std::string norm_title;
                    std::string norm_raw_title;
                    std::string norm_serial;
                    std::string norm_code;
                    std::vector<std::string> regions;
                };
                std::vector<ItemMatchMeta> item_metas(loaded.size());
                for (std::size_t idx = 0; idx < loaded.size(); ++idx) {
                    const auto& item = loaded[idx];
                    auto& m = item_metas[idx];
                    m.norm_title = NormalizeTitleForMatch(item.title);
                    m.norm_raw_title = NormalizeTitleForMatch(item.raw_title);
                    m.norm_serial = NormalizeSerialForMatch(item.serial_id);
                    m.norm_code = NormalizeSerialForMatch(item.code_name);
                    m.regions = SplitRegionTokens(item.regions);
                    if (m.regions.empty()) {
                        m.regions = ExtractRegionsFromText(item.raw_title);
                    }
                }

                auto regions_compatible = [](const std::vector<std::string>& a, const std::vector<std::string>& b) {
                    if (a.empty() || b.empty()) {
                        return true;
                    }
                    for (const auto& ra : a) {
                        if (std::find(b.begin(), b.end(), ra) != b.end()) {
                            return true;
                        }
                    }
                    return false;
                };

                std::vector<bool> item_claimed(loaded.size(), false);

                for (const auto& rom : local_roms) {
                    const QtInstalledRecord* rec = nullptr;
                    for (const auto& r : tracked) {
                        if (r.path == rom.path) {
                            rec = &r;
                            break;
                        }
                    }
                    if (!rec) {
                        for (const auto& r : tracked) {
                            const std::string r_fn = PathToUtf8(Utf8ToPath(r.path).filename());
                            if (!r_fn.empty() && ToLowerAscii(r_fn) == ToLowerAscii(rom.filename)) {
                                rec = &r;
                                break;
                            }
                        }
                    }

                    const bool local_is_translated = rec ? (rec->is_translated || rec->is_rus) : rom.is_rus;
                    const std::string local_tr_ver = [&]() {
                        if (rec && !rec->translation_version.empty()) {
                            return CleanVersion(rec->translation_version);
                        }
                        if (local_is_translated) {
                            if (rec && !rec->version.empty()) {
                                return CleanVersion(rec->version);
                            }
                            return rom.version;
                        }
                        return std::string{};
                    }();
                    const std::string local_base_ver = [&]() {
                        if (rec && !rec->version.empty()) {
                            return CleanVersion(rec->version);
                        }
                        if (!local_is_translated) {
                            return rom.version;
                        }
                        return std::string{};
                    }();
                    const std::string local_eff_ver =
                        local_is_translated ? (!local_tr_ver.empty() ? local_tr_ver : local_base_ver) : local_base_ver;
                    const int local_build = rec && rec->translation_build > 0 ? rec->translation_build : rom.build;
                    const std::vector<std::string>& local_regions =
                        (rec && !rec->regions.empty()) ? rec->regions : rom.regions;
                    const std::string local_serial = NormalizeSerialForMatch(rom.serial_id);
                    const std::string local_code = NormalizeSerialForMatch(rom.code_name);

                    const std::optional<bool> local_new3ds = [&]() -> std::optional<bool> {
                        if (rec && !rec->platform_name.empty()) {
                            return ToLowerAscii(rec->platform_name).find("new") != std::string::npos;
                        }
                        if (rom.has_new_3ds_hint) return true;
                        if (rom.has_old_3ds_hint) return false;
                        return std::nullopt;
                    }();

                    std::optional<std::size_t> best_idx;
                    int best_score = -1;

                    for (std::size_t idx = 0; idx < loaded.size(); ++idx) {
                        if (item_claimed[idx]) {
                            continue;
                        }
                        const auto& item = loaded[idx];
                        const auto& meta = item_metas[idx];

                        const bool indexed_game_match = rec && rec->game_id > 0 && item.game_id == rec->game_id;
                        const bool indexed_rel_match =
                            rec && rec->translation_release_id > 0 &&
                            item.translation_release_id == rec->translation_release_id;

                        const bool serial_match =
                            (!local_serial.empty() && local_serial.size() >= 6 &&
                             (local_serial == meta.norm_serial || local_serial == meta.norm_code)) ||
                            (!local_code.empty() && local_code.size() >= 6 &&
                             (local_code == meta.norm_code || local_code == meta.norm_serial));

                        const bool title_match =
                            !rom.normalized_title.empty() && rom.normalized_title.size() >= 3 &&
                            (rom.normalized_title == meta.norm_title || rom.normalized_title == meta.norm_raw_title);

                        if (!indexed_game_match && !indexed_rel_match && !serial_match && !title_match) {
                            continue;
                        }

                        if (!indexed_game_match && !indexed_rel_match && local_new3ds.has_value() &&
                            item.is_new_3ds != *local_new3ds) {
                            continue;
                        }

                        if (!indexed_game_match && !indexed_rel_match &&
                            !regions_compatible(local_regions, meta.regions)) {
                            continue;
                        }

                        int score = 0;
                        if (indexed_rel_match) score += 10000;
                        if (indexed_game_match) score += 5000;
                        if (serial_match) score += 2000;
                        if (title_match) score += 1000;
                        if (local_new3ds.has_value() && item.is_new_3ds == *local_new3ds) score += 500;
                        if (!local_regions.empty() && !meta.regions.empty() &&
                            regions_compatible(local_regions, meta.regions)) {
                            score += 400;
                        }
                        if (local_is_translated == item.has_rus) score += 250;

                        const std::string& target_ver =
                            item.has_rus
                                ? (!item.translation_version.empty() ? item.translation_version : item.catalog_version)
                                : item.catalog_version;
                        if (!local_eff_ver.empty() && !target_ver.empty() &&
                            CompareVersions(target_ver, local_eff_ver) == 0) {
                            score += 150;
                        }

                        if (score > best_score) {
                            best_score = score;
                            best_idx = idx;
                        }
                    }

                    if (!best_idx) {
                        continue;
                    }

                    auto& item = loaded[*best_idx];
                    const auto& meta = item_metas[*best_idx];
                    item_claimed[*best_idx] = true;
                    item.matched_local_path = rom.path;
                    item.matched_local_version = local_eff_ver;

                    const bool has_remote_tr =
                        !item.translation_url.empty() || item.translation_release_id > 0 || !item.translation_version.empty();

                    // Case 1: Translation update (e.g. 1.4 -> 1.5)
                    if (has_remote_tr &&
                        (local_is_translated || (rec && rec->translation_release_id > 0))) {
                        const bool newer_by_build =
                            item.translation_build > 0 && local_build > 0 && item.translation_build > local_build;
                        const bool newer_by_ver =
                            !item.translation_version.empty() && !local_eff_ver.empty() &&
                            CompareVersions(item.translation_version, local_eff_ver) > 0;
                        const bool newer_by_rel =
                            rec && rec->translation_release_id > 0 && item.translation_release_id > 0 &&
                            item.translation_release_id > rec->translation_release_id &&
                            (newer_by_build || newer_by_ver ||
                             (!item.translation_version.empty() &&
                              ToLowerAscii(item.translation_version) != ToLowerAscii(local_eff_ver)));
                        const bool newer_vs_default =
                            local_eff_ver.empty() && !item.translation_version.empty() &&
                            !(rec && rec->translation_release_id > 0 &&
                              rec->translation_release_id == item.translation_release_id) &&
                            CompareVersions(item.translation_version, "1.0") > 0;

                        if (newer_by_build || newer_by_ver || newer_by_rel || newer_vs_default) {
                            item.update_available = true;
                            item.is_installed = false;
                            item.update_label = (local_eff_ver.empty() ? "RUS" : local_eff_ver) + " -> " +
                                                (!item.translation_version.empty() ? item.translation_version : "RUS");
                            continue;
                        }
                    }

                    // Case 2: Base catalog version update
                    if (!item.catalog_version.empty() && !local_base_ver.empty() &&
                        CompareVersions(item.catalog_version, local_base_ver) > 0) {
                        item.update_available = true;
                        item.is_installed = false;
                        item.update_label = local_base_ver + " -> " + item.catalog_version;
                        continue;
                    }

                    // Case 3: ENG local ROM vs RUS translation available on site
                    if (!local_is_translated && (!item.translation_url.empty() || item.translation_release_id > 0)) {
                        item.update_available = true;
                        item.is_installed = false;
                        item.update_label = (local_base_ver.empty() ? "ENG" : local_base_ver) + " -> RUS" +
                                            (!item.translation_version.empty() ? (" " + item.translation_version) : "");
                        continue;
                    }

                    // Case 4: Strict installed check
                    bool installed_ok = false;
                    if (rec && rec->game_id == item.game_id &&
                        (item.translation_release_id == 0 || rec->translation_release_id == item.translation_release_id) &&
                        regions_compatible(local_regions, meta.regions)) {
                        const std::string& target_ver =
                            item.has_rus
                                ? (!item.translation_version.empty() ? item.translation_version : item.catalog_version)
                                : item.catalog_version;
                        if (local_eff_ver.empty() || target_ver.empty() ||
                            CompareVersions(target_ver, local_eff_ver) <= 0) {
                            installed_ok = true;
                        }
                    } else if (local_is_translated == item.has_rus &&
                               regions_compatible(local_regions, meta.regions)) {
                        const std::string& target_ver =
                            item.has_rus
                                ? (!item.translation_version.empty() ? item.translation_version : item.catalog_version)
                                : item.catalog_version;
                        if (local_eff_ver.empty()) {
                            installed_ok = target_ver.empty() || CompareVersions(target_ver, "1.0") == 0;
                        } else {
                            installed_ok = (target_ver.empty() && CompareVersions(local_eff_ver, "1.0") == 0) ||
                                           (!target_ver.empty() && CompareVersions(target_ver, local_eff_ver) == 0);
                        }
                    }

                    if (installed_ok) {
                        item.is_installed = true;
                    } else {
                        item.matched_local_path.clear();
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
            err_msg = "parse_failed";
        }

        if (!closed_flag->load() && self) {
            QMetaObject::invokeMethod(
                self,
                [self, closed_flag, loaded = std::move(loaded), err_msg]() mutable {
                    if (closed_flag->load() || !self) {
                        return;
                    }
                    self->refresh_btn->setEnabled(true);
                    if (err_msg == "connect_failed") {
                        self->status_label->setText(tr("Failed to connect to STORM GAMES WORLD"));
                        return;
                    }
                    if (err_msg == "parse_failed") {
                        self->status_label->setText(tr("Failed to parse catalog response"));
                        return;
                    }
                    self->all_items = std::move(loaded);
                    if (!self->user_selected_tab && self->tab_bar->currentIndex() == 0) {
                        bool has_3ds = false;
                        bool has_new3ds = false;
                        for (const auto& item : self->all_items) {
                            if (item.is_new_3ds) has_new3ds = true;
                            else has_3ds = true;
                        }
                        if (!has_3ds && has_new3ds) {
                            self->updating_tabs = true;
                            self->tab_bar->setCurrentIndex(1);
                            self->updating_tabs = false;
                        }
                    }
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
    const int tab_idx = tab_bar->currentIndex();
    int updates_count = 0;

    for (int i = 0; i < static_cast<int>(all_items.size()); ++i) {
        const auto& item = all_items[i];
        if (item.update_available) {
            ++updates_count;
        }
        if (tab_idx == 0 && item.is_new_3ds) {
            continue;
        }
        if (tab_idx == 1 && !item.is_new_3ds) {
            continue;
        }
        if (tab_idx == 2 && !item.has_rus) {
            continue;
        }
        if (tab_idx == 3 && !item.update_available) {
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

    updating_tabs = true;
    tab_bar->setTabText(3, tr("Updates (%1)").arg(updates_count));
    updating_tabs = false;

    table->setRowCount(static_cast<int>(visible_indices.size()));
    for (int r = 0; r < static_cast<int>(visible_indices.size()); ++r) {
        const auto& item = all_items[visible_indices[r]];
        auto* title_item = new QTableWidgetItem(QString::fromUtf8(item.title.c_str()));
        const auto cached_it = cover_pixmap_cache.find(item.key);
        if (cached_it != cover_pixmap_cache.end() && !cached_it->second.isNull()) {
            title_item->setIcon(QIcon(cached_it->second));
        }
        table->setItem(r, 0, title_item);
        table->setItem(r, 1, new QTableWidgetItem(QString::fromUtf8(item.platform_name.c_str())));
        table->setItem(r, 2, new QTableWidgetItem(QString::fromUtf8(item.regions.c_str())));
        table->setItem(r, 3, new QTableWidgetItem(QString::fromUtf8(item.catalog_version.c_str())));
        table->setItem(r, 4, new QTableWidgetItem(QString::fromUtf8(item.code_name.c_str())));
        table->setItem(r, 5, new QTableWidgetItem(QString::fromUtf8(item.serial_id.c_str())));
        table->setItem(r, 6, new QTableWidgetItem(QString::fromUtf8(item.translation_author.c_str())));
        table->setItem(r, 7, new QTableWidgetItem(QString::fromUtf8(item.translation_version.c_str())));
        table->setItem(r, 8, new QTableWidgetItem(FormatTranslationType(item.translation_type)));
        table->setItem(r, 9, new QTableWidgetItem(QString::fromUtf8(item.size_label.c_str())));

        QString status_str;
        if (item.update_available) {
            status_str = item.update_label.empty()
                             ? tr("Update")
                             : tr("Update: %1").arg(QString::fromUtf8(item.update_label.c_str()));
        } else if (item.is_installed) {
            status_str = tr("Installed");
        } else {
            status_str = tr("Available");
        }
        table->setItem(r, 10, new QTableWidgetItem(status_str));
    }

    status_label->setText(
        tr("Loaded %1 games (%2 updates found)").arg(visible_indices.size()).arg(updates_count));
    UpdateActionButtonState();
    StartVisibleCoversLoad();
}

void SgwStoreDialog::StartVisibleCoversLoad() {
    const std::uint64_t gen = cover_generation->fetch_add(1) + 1;
    struct CoverJob {
        int row;
        SgwQtStoreItem item;
    };
    auto jobs = std::make_shared<std::vector<CoverJob>>();
    for (int r = 0; r < static_cast<int>(visible_indices.size()); ++r) {
        const auto& item = all_items[visible_indices[r]];
        if (cover_pixmap_cache.find(item.key) == cover_pixmap_cache.end()) {
            jobs->push_back(CoverJob{r, item});
        }
    }
    if (jobs->empty()) {
        return;
    }

    QPointer<SgwStoreDialog> self(this);
    const auto closed_flag = dialog_closed;
    const auto gen_ptr = cover_generation;
    auto next_idx = std::make_shared<std::atomic<std::size_t>>(0);
    const int worker_count = std::min<int>(3, static_cast<int>(jobs->size()));

    for (int w = 0; w < worker_count; ++w) {
        std::thread([self, closed_flag, gen_ptr, gen, jobs, next_idx]() {
            while (!closed_flag->load() && gen_ptr->load() == gen) {
                const std::size_t idx = next_idx->fetch_add(1);
                if (idx >= jobs->size()) {
                    break;
                }
                const auto& job = (*jobs)[idx];
                const QImage img = LoadCoverImageForItem(job.item);
                if (img.isNull() || closed_flag->load() || gen_ptr->load() != gen || !self) {
                    continue;
                }
                const int row = job.row;
                const std::string item_key = job.item.key;
                QMetaObject::invokeMethod(
                    self,
                    [self, closed_flag, gen_ptr, gen, row, item_key, img]() {
                        if (closed_flag->load() || !self || gen_ptr->load() != gen) {
                            return;
                        }
                        const QPixmap pm = QPixmap::fromImage(img);
                        if (pm.isNull()) {
                            return;
                        }
                        self->cover_pixmap_cache[item_key] = pm;
                        if (row >= 0 && row < self->table->rowCount() &&
                            row < static_cast<int>(self->visible_indices.size()) &&
                            self->all_items[self->visible_indices[row]].key == item_key) {
                            if (auto* cell = self->table->item(row, 0)) {
                                cell->setIcon(QIcon(pm));
                            }
                        }
                    },
                    Qt::QueuedConnection);
            }
        }).detach();
    }
}

void SgwStoreDialog::OnSearchOrFilterChanged() {
    PopulateTable();
}

void SgwStoreDialog::OnTabChanged(int) {
    if (updating_tabs) {
        return;
    }
    user_selected_tab = true;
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
    if (item.update_available || item.is_installed) {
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
        std::string result_code;
        std::string error_detail;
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
            std::error_code ec;
            std::filesystem::create_directories(temp_dir, ec);
            const std::filesystem::path part_path = temp_dir / "download.part";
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
                suggested_name.clear();
                dl_bytes = 0;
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
                if (cancel_flag->load()) {
                    result_code = "cancelled";
                } else {
                    result_code = "dl_error";
                    error_detail = !preferred_404_error.empty() ? preferred_404_error : last_dl_error;
                }
            } else {
                const std::string raw_name = !suggested_name.empty() ? suggested_name : fallback_name;
                std::filesystem::path ready_rom = part_path;
                std::string final_name = SanitizeFileName(raw_name, fallback_name);

                bool looks_zip = false;
                const std::string lower_raw = ToLowerAscii(final_name);
                if (lower_raw.size() >= 4 && lower_raw.substr(lower_raw.size() - 4) == ".zip") {
                    looks_zip = true;
                } else {
                    std::ifstream sig_in(part_path, std::ios::binary);
                    char magic[4]{};
                    if (sig_in.read(magic, 4) && magic[0] == 'P' && magic[1] == 'K' &&
                        magic[2] == 0x03 && magic[3] == 0x04) {
                        looks_zip = true;
                    }
                }

                if (looks_zip) {
                    const std::filesystem::path zip_path = temp_dir / "archive.zip";
                    const std::filesystem::path extract_dir = temp_dir / "unpacked";
                    std::filesystem::remove_all(extract_dir, ec);
                    std::filesystem::create_directories(extract_dir, ec);
                    std::filesystem::remove(zip_path, ec);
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
                                final_name = SanitizeFileName(PathToUtf8(entry.path().filename()), fallback_name);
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
                    result_code = "no_rom";
                } else {
                    const std::uint64_t expected_size = std::filesystem::file_size(ready_rom, ec);
                    bool payload_valid = !ec && expected_size > 0;
                    if (payload_valid && !looks_zip && dl_bytes > 0 && expected_size != dl_bytes) {
                        payload_valid = false;
                    }
                    if (payload_valid && expected_size < 4096) {
                        std::ifstream head_in(ready_rom, std::ios::binary);
                        std::string head(std::min<std::size_t>(static_cast<std::size_t>(expected_size), 64), '\0');
                        if (head_in.read(head.data(), static_cast<std::streamsize>(head.size()))) {
                            const std::string low_head = ToLowerAscii(TrimAscii(head));
                            if (low_head.rfind("<!doctype", 0) == 0 ||
                                low_head.rfind("<html", 0) == 0 ||
                                low_head.rfind("{\"error", 0) == 0) {
                                payload_valid = false;
                            }
                        }
                    }

                    if (!payload_valid) {
                        result_code = "verify_failed";
                    } else {
                        const std::filesystem::path dest_folder = Utf8ToPath(target_dir);
                        std::filesystem::create_directories(dest_folder, ec);

                        const std::filesystem::path dest_file = dest_folder / Utf8ToPath(final_name);

                        // Delete matched old ROM and any existing file at target path AFTER payload verification
                        if (!item.matched_local_path.empty()) {
                            const auto old_p = Utf8ToPath(item.matched_local_path);
                            if (old_p != dest_file) {
                                std::filesystem::remove(old_p, ec);
                            }
                        }
                        std::filesystem::remove(dest_file, ec);

                        std::filesystem::rename(ready_rom, dest_file, ec);
                        if (ec) {
                            ec.clear();
                            std::filesystem::copy_file(ready_rom, dest_file,
                                                       std::filesystem::copy_options::overwrite_existing, ec);
                            std::filesystem::remove(ready_rom, ec);
                        }

                        const std::uint64_t written_size = std::filesystem::file_size(dest_file, ec);
                        if (ec || written_size != expected_size || written_size == 0) {
                            std::filesystem::remove(dest_file, ec);
                            result_code = "verify_failed";
                        } else {
                            final_dest_utf8 = PathToUtf8(dest_file);
                            const bool is_tr = use_translation || item.has_rus;
                            std::vector<std::string> rec_regions = SplitRegionTokens(item.regions);
                            if (rec_regions.empty()) {
                                rec_regions = ExtractRegionsFromText(final_name);
                            }
                            UpsertInstalledIndex(
                                QtInstalledRecord{
                                    .path = final_dest_utf8,
                                    .game_id = item.game_id,
                                    .translation_release_id = item.translation_release_id,
                                    .version = item.catalog_version,
                                    .translation_version = item.translation_version,
                                    .translation_build = item.translation_build,
                                    .regions = std::move(rec_regions),
                                    .platform_name = item.platform_name,
                                    .is_translated = is_tr,
                                    .is_rus = is_tr,
                                },
                                item.matched_local_path);
                            success = true;
                            result_code = "ok";
                        }
                    }
                }
            }
            std::filesystem::remove_all(temp_dir, ec);
        } catch (...) {
            result_code = "unexpected";
        }

        if (!closed_flag->load() && self) {
            QMetaObject::invokeMethod(
                self,
                [self, closed_flag, success, result_code, error_detail]() {
                    if (closed_flag->load() || !self) {
                        return;
                    }
                    self->is_downloading.store(false);
                    self->progress_bar->setVisible(false);
                    self->cancel_btn->setVisible(false);
                    self->refresh_btn->setEnabled(true);
                    if (result_code == "ok") {
                        self->status_label->setText(tr("Installed successfully"));
                    } else if (result_code == "cancelled") {
                        self->status_label->setText(tr("Download cancelled"));
                    } else if (result_code == "no_rom") {
                        self->status_label->setText(tr("No playable 3DS ROM found inside downloaded package"));
                    } else if (result_code == "verify_failed") {
                        self->status_label->setText(tr("File verification failed after copy"));
                    } else if (result_code == "dl_error") {
                        self->status_label->setText(QString::fromUtf8(error_detail.c_str()));
                    } else {
                        self->status_label->setText(tr("Unexpected installation error"));
                    }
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
