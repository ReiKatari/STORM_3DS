// Copyright 2026 STORM TEAM
// Licensed under GPLv2 or any later version
// Refer to the misc/licenses/gplv2.txt file included.

#include <algorithm>
#include <atomic>
#include <cstdint>
#include <filesystem>
#include <fstream>
#include <functional>
#include <memory>
#ifdef _WIN32
#include <windows.h>
#include <shellapi.h>
#include <winhttp.h>
#endif
#include <QDate>
#include <QDesktopServices>
#include <QDir>
#include <QElapsedTimer>
#include <QFileInfo>
#include <QFrame>
#include <QHBoxLayout>
#include <QLabel>
#include <QLocale>
#include <QMap>
#include <QMetaObject>
#include <QPainter>
#include <QPixmap>
#include <QPointer>
#include <QProgressBar>
#include <QPushButton>
#include <QRegularExpression>
#include <QSettings>
#include <QTextBrowser>
#include <QUrl>
#include <QVBoxLayout>
#include <QtConcurrent/QtConcurrentRun>
#include "citra_qt/storm_theme.h"
#include "citra_qt/uisettings.h"
#include "citra_qt/update_dialog.h"

namespace {

QString NormalizeLocaleCode(const QString& raw) {
    QString clean = raw.trimmed().toLower().replace(QLatin1Char('_'), QLatin1Char('-'));
    if (clean == QStringLiteral("in") || clean.startsWith(QStringLiteral("in-"))) {
        clean = QStringLiteral("id") + clean.mid(2);
    } else if (clean == QStringLiteral("iw") || clean.startsWith(QStringLiteral("iw-"))) {
        clean = QStringLiteral("he") + clean.mid(2);
    }
    return clean;
}

QString MatchReleaseLanguageHeading(const QString& raw_heading) {
    QString trimmed = raw_heading.trimmed();
    while (trimmed.startsWith(QLatin1Char('#'))) {
        trimmed.remove(0, 1);
    }
    trimmed = trimmed.trimmed();
    while (trimmed.endsWith(QLatin1Char(':')) || trimmed.endsWith(QChar(0xFF1A))) {
        trimmed.chop(1);
    }
    trimmed = trimmed.trimmed();
    if (trimmed.startsWith(QLatin1Char('[')) && trimmed.endsWith(QLatin1Char(']'))) {
        trimmed = trimmed.mid(1, trimmed.size() - 2).trimmed();
    }
    trimmed = trimmed.toLower().replace(QLatin1Char('_'), QLatin1Char('-'));
    if (trimmed == QStringLiteral("ru") || trimmed.contains(QStringLiteral("русский")) ||
        trimmed.contains(QStringLiteral("russian"))) {
        return QStringLiteral("ru");
    }
    if (trimmed == QStringLiteral("en") || trimmed.contains(QStringLiteral("english")) ||
        trimmed.contains(QStringLiteral("английск"))) {
        return QStringLiteral("en");
    }
    if (trimmed == QStringLiteral("de") || trimmed.contains(QStringLiteral("deutsch")) ||
        trimmed.contains(QStringLiteral("german"))) {
        return QStringLiteral("de");
    }
    if (trimmed == QStringLiteral("es") || trimmed.contains(QStringLiteral("español")) ||
        trimmed.contains(QStringLiteral("espanol")) ||
        trimmed.contains(QStringLiteral("spanish"))) {
        return QStringLiteral("es");
    }
    if (trimmed == QStringLiteral("fr") || trimmed.contains(QStringLiteral("français")) ||
        trimmed.contains(QStringLiteral("francais")) ||
        trimmed.contains(QStringLiteral("french"))) {
        return QStringLiteral("fr");
    }
    if (trimmed == QStringLiteral("id") ||
        trimmed.contains(QStringLiteral("bahasa indonesia")) ||
        trimmed.contains(QStringLiteral("indonesian"))) {
        return QStringLiteral("id");
    }
    if (trimmed == QStringLiteral("it") || trimmed.contains(QStringLiteral("italiano")) ||
        trimmed.contains(QStringLiteral("italian"))) {
        return QStringLiteral("it");
    }
    if (trimmed == QStringLiteral("ja") || trimmed.contains(QStringLiteral("日本語")) ||
        trimmed.contains(QStringLiteral("japanese"))) {
        return QStringLiteral("ja");
    }
    if (trimmed == QStringLiteral("ko") || trimmed.contains(QStringLiteral("한국어")) ||
        trimmed.contains(QStringLiteral("korean"))) {
        return QStringLiteral("ko");
    }
    if (trimmed == QStringLiteral("hi") || trimmed.contains(QStringLiteral("हिन्दी")) ||
        trimmed.contains(QStringLiteral("hindi"))) {
        return QStringLiteral("hi");
    }
    if (trimmed == QStringLiteral("pt-br") || trimmed.contains(QStringLiteral("português")) ||
        trimmed.contains(QStringLiteral("portugues")) ||
        trimmed.contains(QStringLiteral("portuguese")) || trimmed == QStringLiteral("pt")) {
        return trimmed.contains(QStringLiteral("br")) ? QStringLiteral("pt-br")
                                                     : QStringLiteral("pt");
    }
    if (trimmed == QStringLiteral("zh-hans") || trimmed == QStringLiteral("zh-cn") ||
        trimmed == QStringLiteral("zh") || trimmed.contains(QStringLiteral("简体中文")) ||
        trimmed.contains(QStringLiteral("中文")) || trimmed.contains(QStringLiteral("chinese"))) {
        return (trimmed.contains(QStringLiteral("hans")) ||
                trimmed.contains(QStringLiteral("cn")) || trimmed.contains(QStringLiteral("简体")))
                   ? QStringLiteral("zh-hans")
                   : QStringLiteral("zh");
    }
    return {};
}

QString SelectLocalizedReleaseNotes(const QString& raw, const QString& ui_language,
                                    const QLocale& locale) {
    QString normalized = raw;
    normalized.replace(QStringLiteral("\r\n"), QStringLiteral("\n"));
    const QStringList lines = normalized.split(QLatin1Char('\n'));

    static const QRegularExpression kCommentTagRe(
        QStringLiteral("<!--\\s*lang\\s*:\\s*([a-zA-Z_-]+)\\s*-->"),
        QRegularExpression::CaseInsensitiveOption);
    static const QRegularExpression kCommentEndRe(QStringLiteral("<!--\\s*/lang\\s*-->"),
                                                  QRegularExpression::CaseInsensitiveOption);
    static const QRegularExpression kHtmlCommentLineRe(QStringLiteral("^\\s*<!--.*-->\\s*$"));

    QMap<QString, QStringList> marker_sections;
    QStringList marker_order;
    QString active_marker;
    for (const QString& line : lines) {
        const auto m = kCommentTagRe.match(line);
        if (m.hasMatch()) {
            active_marker = NormalizeLocaleCode(m.captured(1));
            if (!marker_sections.contains(active_marker)) {
                marker_order.append(active_marker);
            }
            QString stripped = line;
            stripped.remove(kCommentTagRe);
            stripped.remove(kCommentEndRe);
            stripped = stripped.trimmed();
            if (!stripped.isEmpty()) {
                marker_sections[active_marker].append(stripped);
            }
            if (kCommentEndRe.match(line).hasMatch()) {
                active_marker.clear();
            }
            continue;
        }
        if (kCommentEndRe.match(line).hasMatch()) {
            active_marker.clear();
            continue;
        }
        if (!active_marker.isEmpty() && !kHtmlCommentLineRe.match(line).hasMatch()) {
            marker_sections[active_marker].append(line);
        }
    }

    QMap<QString, QStringList> heading_sections;
    QStringList heading_order;
    if (marker_sections.size() < 2) {
        QString active_heading;
        for (const QString& line : lines) {
            const QString trimmed = line.trimmed();
            if (trimmed.startsWith(QStringLiteral("## ")) ||
                trimmed.startsWith(QStringLiteral("### "))) {
                const QString detected = MatchReleaseLanguageHeading(trimmed);
                if (!detected.isEmpty()) {
                    active_heading = detected;
                    if (!heading_sections.contains(detected)) {
                        heading_order.append(detected);
                    }
                    continue;
                }
            }
            if (!active_heading.isEmpty() && !kHtmlCommentLineRe.match(line).hasMatch()) {
                heading_sections[active_heading].append(line);
            }
        }
    }

    const bool use_markers = marker_sections.size() >= 2;
    const bool use_headings = !use_markers && heading_sections.size() >= 2;
    if (!use_markers && !use_headings) {
        QStringList clean;
        for (const QString& line : lines) {
            if (!kHtmlCommentLineRe.match(line).hasMatch()) {
                clean.append(line);
            }
        }
        return clean.join(QLatin1Char('\n')).trimmed();
    }

    const auto& chosen_map = use_markers ? marker_sections : heading_sections;
    const auto& chosen_order = use_markers ? marker_order : heading_order;

    QStringList candidates;
    const QString pref_bcp = NormalizeLocaleCode(ui_language);
    if (!pref_bcp.isEmpty()) {
        const QString pref_base = pref_bcp.section(QLatin1Char('-'), 0, 0);
        candidates.append(pref_bcp);
        if (pref_base == QStringLiteral("zh")) {
            candidates.append(QStringLiteral("zh-hans"));
        }
        if (pref_base == QStringLiteral("pt")) {
            candidates.append(QStringLiteral("pt-br"));
        }
        if (!pref_base.isEmpty()) {
            candidates.append(pref_base);
        }
    }

    const QString bcp = NormalizeLocaleCode(locale.bcp47Name());
    const QString base_lang = bcp.section(QLatin1Char('-'), 0, 0);
    if (!bcp.isEmpty()) {
        candidates.append(bcp);
    }
    if (base_lang == QStringLiteral("zh")) {
        candidates.append(QStringLiteral("zh-hans"));
    }
    if (base_lang == QStringLiteral("pt")) {
        candidates.append(QStringLiteral("pt-br"));
    }
    if (!base_lang.isEmpty()) {
        candidates.append(base_lang);
    }
    candidates.append(QStringLiteral("en"));
    candidates.append(QStringLiteral("ru"));

    for (const QString& key : candidates) {
        const auto it = chosen_map.constFind(key);
        if (it != chosen_map.constEnd() && !it.value().join(QString()).trimmed().isEmpty()) {
            return it.value().join(QLatin1Char('\n')).trimmed();
        }
    }
    for (const QString& key : chosen_order) {
        const auto it = chosen_map.constFind(key);
        if (it != chosen_map.constEnd() && !it.value().join(QString()).trimmed().isEmpty()) {
            return it.value().join(QLatin1Char('\n')).trimmed();
        }
    }
    return normalized.trimmed();
}

QString FormatArchiveSize(std::uint64_t bytes) {
    if (bytes == 0) {
        return {};
    }
    const double mb = static_cast<double>(bytes) / (1024.0 * 1024.0);
    return QString::number(mb, 'f', 1) + QStringLiteral(" MB");
}

QString FormatReleaseDate(const std::string& published_at) {
    if (published_at.size() < 10) {
        return QString::fromStdString(published_at);
    }
    const QDate dt = QDate::fromString(QString::fromStdString(published_at).left(10),
                                       QStringLiteral("yyyy-MM-dd"));
    if (dt.isValid()) {
        return dt.toString(QStringLiteral("dd.MM.yyyy"));
    }
    return QString::fromStdString(published_at).left(10);
}

QPixmap BuildUpdateBadgePixmap(const QColor& color, int size) {
    QPixmap pm(size, size);
    pm.fill(Qt::transparent);
    QPainter p(&pm);
    p.setRenderHint(QPainter::Antialiasing, true);
    QPen pen(color, 2.0, Qt::SolidLine, Qt::RoundCap, Qt::RoundJoin);
    p.setPen(pen);
    const double cx = size * 0.5;
    p.drawLine(QPointF(cx, size * 0.22), QPointF(cx, size * 0.66));
    p.drawLine(QPointF(cx - size * 0.18, size * 0.48), QPointF(cx, size * 0.66));
    p.drawLine(QPointF(cx + size * 0.18, size * 0.48), QPointF(cx, size * 0.66));
    p.drawLine(QPointF(size * 0.26, size * 0.78), QPointF(size * 0.74, size * 0.78));
    return pm;
}

QFrame* BuildVersionPill(const QString& label_text, const QString& version_text, bool accent,
                         const StormTheme::ThemeDef& theme, const QColor& acc) {
    auto* frame = new QFrame();
    frame->setFrameShape(QFrame::StyledPanel);
    if (accent) {
        const QString fill = QStringLiteral("rgba(%1, %2, %3, 36)")
                                 .arg(acc.red())
                                 .arg(acc.green())
                                 .arg(acc.blue());
        frame->setStyleSheet(
            QStringLiteral("QFrame { border: 1px solid %1; border-radius: 10px; padding: 6px 10px; "
                           "background-color: %2; }")
                .arg(acc.name(), fill));
    } else {
        frame->setStyleSheet(
            QStringLiteral("QFrame { border: 1px solid %1; border-radius: 10px; padding: 6px 10px; "
                           "background-color: %2; }")
                .arg(theme.border, theme.bg));
    }

    auto* layout = new QVBoxLayout(frame);
    layout->setContentsMargins(6, 5, 6, 5);
    layout->setSpacing(2);

    auto* title_lbl = new QLabel(label_text);
    title_lbl->setAlignment(Qt::AlignCenter);
    title_lbl->setStyleSheet(
        QStringLiteral("border: none; background: transparent; font-size: 11px; color: %1;")
            .arg(theme.text_secondary));

    auto* ver_lbl = new QLabel(version_text);
    ver_lbl->setAlignment(Qt::AlignCenter);
    ver_lbl->setStyleSheet(
        accent ? QStringLiteral(
                     "border: none; background: transparent; font-weight: bold; font-size: 14px; "
                     "color: %1;")
                     .arg(acc.name())
               : QStringLiteral(
                     "border: none; background: transparent; font-weight: bold; font-size: 14px; "
                     "color: %1;")
                     .arg(theme.text_primary));

    layout->addWidget(title_lbl);
    layout->addWidget(ver_lbl);
    return frame;
}

QLabel* BuildMetadataChip(const QString& text, bool highlighted, const StormTheme::ThemeDef& theme,
                          const QColor& acc, QWidget* parent) {
    auto* chip = new QLabel(text, parent);
    if (highlighted) {
        const QString fill = QStringLiteral("rgba(%1, %2, %3, 32)")
                                 .arg(acc.red())
                                 .arg(acc.green())
                                 .arg(acc.blue());
        chip->setStyleSheet(
            QStringLiteral("QLabel { border: 1px solid %1; border-radius: 8px; padding: 4px 9px; "
                           "font-size: 11px; font-weight: 600; background-color: %2; color: %3; }")
                .arg(acc.name(), fill, theme.text_primary));
    } else {
        chip->setStyleSheet(
            QStringLiteral("QLabel { border: 1px solid %1; border-radius: 8px; padding: 4px 9px; "
                           "font-size: 11px; background-color: %2; color: %3; }")
                .arg(theme.border, theme.surface_alt, theme.text_secondary));
    }
    return chip;
}

bool VerifyDownloadedPayloadHeader(const std::filesystem::path& file_path,
                                   const QString& file_name) {
    std::ifstream in(file_path, std::ios::binary);
    if (!in.is_open()) {
        return false;
    }
    char hdr[4]{};
    in.read(hdr, 4);
    if (in.gcount() < 2) {
        return false;
    }
    if (file_name.endsWith(QStringLiteral(".exe"), Qt::CaseInsensitive)) {
        return hdr[0] == 'M' && hdr[1] == 'Z';
    }
    if (file_name.endsWith(QStringLiteral(".zip"), Qt::CaseInsensitive)) {
        return hdr[0] == 'P' && hdr[1] == 'K';
    }
    return true;
}

#ifdef _WIN32
bool DownloadFileWinHttp(const std::wstring& url, const std::wstring& dest_path,
                         const std::shared_ptr<std::atomic<bool>>& cancel_flag,
                         const std::function<void(std::uint64_t, std::uint64_t)>& on_progress) {
    URL_COMPONENTS uc{};
    uc.dwStructSize = sizeof(uc);
    wchar_t host_buf[512]{};
    wchar_t path_buf[2048]{};
    uc.lpszHostName = host_buf;
    uc.dwHostNameLength = static_cast<DWORD>(std::size(host_buf));
    uc.lpszUrlPath = path_buf;
    uc.dwUrlPathLength = static_cast<DWORD>(std::size(path_buf));
    if (!WinHttpCrackUrl(url.c_str(), static_cast<DWORD>(url.size()), 0, &uc)) {
        return false;
    }

    HINTERNET hSession =
        WinHttpOpen(L"STORM-3DS-Updater/1.24.0", WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY,
                    WINHTTP_NO_PROXY_NAME, WINHTTP_NO_PROXY_BYPASS, 0);
    if (!hSession) {
        return false;
    }
    WinHttpSetTimeouts(hSession, 15000, 15000, 30000, 30000);
    DWORD redirect_policy = WINHTTP_OPTION_REDIRECT_POLICY_ALWAYS;
    WinHttpSetOption(hSession, WINHTTP_OPTION_REDIRECT_POLICY, &redirect_policy,
                     sizeof(redirect_policy));

    HINTERNET hConnect = WinHttpConnect(hSession, host_buf, uc.nPort, 0);
    if (!hConnect) {
        WinHttpCloseHandle(hSession);
        return false;
    }

    const DWORD flags = (uc.nScheme == INTERNET_SCHEME_HTTPS) ? WINHTTP_FLAG_SECURE : 0;
    HINTERNET hRequest = WinHttpOpenRequest(hConnect, L"GET", path_buf, nullptr, WINHTTP_NO_REFERER,
                                            WINHTTP_DEFAULT_ACCEPT_TYPES, flags);
    if (!hRequest) {
        WinHttpCloseHandle(hConnect);
        WinHttpCloseHandle(hSession);
        return false;
    }

    const wchar_t* headers = L"User-Agent: STORM-3DS-Updater\r\nAccept: application/octet-stream, */*\r\n";
    BOOL ok = WinHttpSendRequest(hRequest, headers, static_cast<DWORD>(-1L), WINHTTP_NO_REQUEST_DATA,
                                 0, 0, 0) &&
              WinHttpReceiveResponse(hRequest, nullptr);
    DWORD status = 0;
    DWORD status_sz = sizeof(status);
    if (ok) {
        WinHttpQueryHeaders(hRequest, WINHTTP_QUERY_STATUS_CODE | WINHTTP_QUERY_FLAG_NUMBER,
                            WINHTTP_HEADER_NAME_BY_INDEX, &status, &status_sz,
                            WINHTTP_NO_HEADER_INDEX);
    }
    if (!ok || status < 200 || status >= 400) {
        WinHttpCloseHandle(hRequest);
        WinHttpCloseHandle(hConnect);
        WinHttpCloseHandle(hSession);
        return false;
    }

    std::uint64_t total_bytes = 0;
    wchar_t len_buf[64]{};
    DWORD len_buf_sz = sizeof(len_buf);
    if (WinHttpQueryHeaders(hRequest, WINHTTP_QUERY_CONTENT_LENGTH, WINHTTP_HEADER_NAME_BY_INDEX,
                            len_buf, &len_buf_sz, WINHTTP_NO_HEADER_INDEX)) {
        total_bytes = _wcstoui64(len_buf, nullptr, 10);
    }

    std::ofstream out(std::filesystem::path(dest_path), std::ios::binary | std::ios::trunc);
    if (!out.is_open()) {
        WinHttpCloseHandle(hRequest);
        WinHttpCloseHandle(hConnect);
        WinHttpCloseHandle(hSession);
        return false;
    }

    std::uint64_t downloaded = 0;
    std::vector<char> buffer(131072);
    while (!cancel_flag->load()) {
        DWORD available = 0;
        if (!WinHttpQueryDataAvailable(hRequest, &available)) {
            ok = FALSE;
            break;
        }
        if (available == 0) {
            break;
        }
        DWORD to_read = std::min<DWORD>(available, static_cast<DWORD>(buffer.size()));
        DWORD read = 0;
        if (!WinHttpReadData(hRequest, buffer.data(), to_read, &read) || read == 0) {
            break;
        }
        out.write(buffer.data(), static_cast<std::streamsize>(read));
        if (!out.good()) {
            ok = FALSE;
            break;
        }
        downloaded += read;
        if (on_progress) {
            on_progress(downloaded, total_bytes);
        }
    }
    out.close();

    WinHttpCloseHandle(hRequest);
    WinHttpCloseHandle(hConnect);
    WinHttpCloseHandle(hSession);

    if (cancel_flag->load() || !ok || downloaded == 0) {
        std::error_code ec;
        std::filesystem::remove(std::filesystem::path(dest_path), ec);
        return false;
    }
    return true;
}
#endif

} // namespace

UpdateDialog::UpdateDialog(const QString& current_version, const UpdateChecker::ReleaseInfo& info,
                           QWidget* parent)
    : QDialog(parent, Qt::WindowTitleHint | Qt::WindowMinMaxButtonsHint |
                          Qt::WindowCloseButtonHint | Qt::WindowSystemMenuHint),
      cancel_flag(std::make_shared<std::atomic<bool>>(false)) {
    setWindowTitle(tr("Update Available"));
    setMinimumSize(540, 560);
    resize(560, 620);

    const auto& theme = StormTheme::CurrentTheme();
    const QColor acc(theme.is_dark ? theme.accent : StormTheme::AccentLinkColor().name());
    setStyleSheet(QStringLiteral("UpdateDialog { background-color: %1; border: 1px solid %2; }")
                      .arg(theme.card, theme.border));

    auto* root = new QVBoxLayout(this);
    root->setContentsMargins(18, 16, 18, 16);
    root->setSpacing(12);

    // Header row matching STORM DS card shell
    auto* header_row = new QHBoxLayout();
    header_row->setSpacing(12);

    auto* icon_badge = new QLabel(this);
    icon_badge->setFixedSize(40, 40);
    icon_badge->setAlignment(Qt::AlignCenter);
    icon_badge->setPixmap(BuildUpdateBadgePixmap(acc, 22));
    icon_badge->setStyleSheet(
        QStringLiteral("QLabel { border: 1px solid %1; border-radius: 12px; background-color: rgba(%2, %3, %4, 36); }")
            .arg(acc.name())
            .arg(acc.red())
            .arg(acc.green())
            .arg(acc.blue()));
    header_row->addWidget(icon_badge);

    auto* header_text_col = new QVBoxLayout();
    header_text_col->setSpacing(2);
    auto* header_title = new QLabel(tr("Update Available"), this);
    header_title->setStyleSheet(
        QStringLiteral("font-size: 16px; font-weight: bold; color: %1;").arg(theme.text_primary));
    auto* header_sub = new QLabel(QStringLiteral("STORM 3DS"), this);
    header_sub->setStyleSheet(
        QStringLiteral("font-size: 11px; color: %1;").arg(theme.text_secondary));
    header_text_col->addWidget(header_title);
    header_text_col->addWidget(header_sub);
    header_row->addLayout(header_text_col, 1);

    auto* close_btn = new QPushButton(QStringLiteral("X"), this);
    close_btn->setFixedSize(32, 32);
    close_btn->setStyleSheet(
        QStringLiteral("QPushButton { border: 1px solid %1; border-radius: 9px; background-color: %2; "
                       "color: %3; font-weight: bold; }")
            .arg(theme.border, theme.surface_alt, theme.text_secondary));
    connect(close_btn, &QPushButton::clicked, this, &QDialog::reject);
    header_row->addWidget(close_btn);
    root->addLayout(header_row);

    auto* divider = new QFrame(this);
    divider->setFrameShape(QFrame::HLine);
    divider->setFixedHeight(1);
    divider->setStyleSheet(QStringLiteral("background-color: %1; border: none;").arg(theme.border));
    root->addWidget(divider);

    QString clean_cur = current_version.trimmed();
    if (clean_cur.startsWith(QLatin1Char('v'), Qt::CaseInsensitive)) {
        clean_cur.remove(0, 1);
    }
    QString clean_new = QString::fromStdString(info.version).trimmed();
    if (clean_new.startsWith(QLatin1Char('v'), Qt::CaseInsensitive)) {
        clean_new.remove(0, 1);
    }

    // Version comparison card
    auto* version_card = new QFrame(this);
    version_card->setStyleSheet(
        QStringLiteral("QFrame { border: 1px solid %1; border-radius: 14px; background-color: %2; }")
            .arg(theme.border, theme.surface_alt));
    auto* version_row = new QHBoxLayout(version_card);
    version_row->setContentsMargins(12, 10, 12, 10);
    version_row->setSpacing(10);
    version_row->addWidget(BuildVersionPill(tr("Current"), clean_cur, false, theme, acc), 1);

    auto* arrow_lbl = new QLabel(QStringLiteral("->"), version_card);
    arrow_lbl->setAlignment(Qt::AlignCenter);
    arrow_lbl->setStyleSheet(
        QStringLiteral("border: none; background: transparent; font-weight: bold; font-size: 15px; color: %1;")
            .arg(acc.name()));
    version_row->addWidget(arrow_lbl);

    version_row->addWidget(BuildVersionPill(tr("New"), clean_new, true, theme, acc), 1);
    root->addWidget(version_card);

    // Metadata chips row (updates dynamically when mirror changes)
    auto* meta_row = new QHBoxLayout();
    meta_row->setSpacing(8);
    auto* mirror_chip = BuildMetadataChip(QString::fromStdString(info.source_name.empty() ? "STORM GAMES WORLD" : info.source_name), true, theme, acc, this);
    auto* size_chip = BuildMetadataChip(FormatArchiveSize(info.asset_size), false, theme, acc, this);
    auto* date_chip = BuildMetadataChip(FormatReleaseDate(info.published_at), false, theme, acc, this);
    size_chip->setVisible(!size_chip->text().isEmpty());
    date_chip->setVisible(!date_chip->text().isEmpty());
    meta_row->addWidget(mirror_chip);
    meta_row->addWidget(size_chip);
    meta_row->addWidget(date_chip);
    meta_row->addStretch(1);
    root->addLayout(meta_row);

    auto* notes_title = new QLabel(tr("What's new:"), this);
    notes_title->setStyleSheet(
        QStringLiteral("font-weight: bold; font-size: 11px; color: %1;").arg(theme.text_secondary));
    root->addWidget(notes_title);

    auto* changelog_browser = new QTextBrowser(this);
    changelog_browser->setOpenExternalLinks(true);
    const QString localized_notes =
        info.changelog_md.empty()
            ? QString()
            : SelectLocalizedReleaseNotes(QString::fromStdString(info.changelog_md),
                                          UISettings::values.language, QLocale());
    const QString md_notes = localized_notes.trimmed().isEmpty()
                                 ? tr("STORM 3DS %1 is ready to download.").arg(clean_new)
                                 : localized_notes;
    changelog_browser->setMarkdown(md_notes);
    changelog_browser->setMinimumHeight(150);
    changelog_browser->setMaximumHeight(240);
    changelog_browser->setStyleSheet(
        QStringLiteral("QTextBrowser { border: 1px solid %1; border-radius: 14px; background-color: %2; "
                       "padding: 10px; color: %3; }")
            .arg(theme.border, theme.bg, theme.text_primary));
    root->addWidget(changelog_browser, 1);

    // Mirror selector below changelog (always shows GitHub | STORM GAMES WORLD, matches STORM DS)
    const QString gh_url = QString::fromStdString(info.github_download_url);
    const QString sgw_url = QString::fromStdString(info.sgw_download_url);
    const QString gh_page_url = QString::fromStdString(info.github_release_url);
    const QString sgw_page_url = QString::fromStdString(info.sgw_release_url);
    const QString gh_asset = QString::fromStdString(
        info.github_asset_name.empty() ? info.asset_name : info.github_asset_name);
    const QString sgw_asset = QString::fromStdString(
        info.sgw_asset_name.empty() ? info.asset_name : info.sgw_asset_name);
    const QString fallback_url =
        QString::fromStdString(info.download_url.empty() ? info.release_url : info.download_url);
    const QString fallback_page_url = QString::fromStdString(info.release_url);
    const QString fallback_asset = QString::fromStdString(info.asset_name);

    const bool has_gh = !gh_url.isEmpty() || info.source_name == "GitHub";
    const bool has_sgw = !sgw_url.isEmpty() || info.source_name == "STORM GAMES WORLD";
    has_gh_source = has_gh;
    has_sgw_source = has_sgw;

    auto selected_source = std::make_shared<QString>(
        (UISettings::values.update_download_source.GetValue() == "github" && has_gh)
            ? QStringLiteral("github")
            : (has_sgw ? QStringLiteral("storm_games_world")
                       : (has_gh ? QStringLiteral("github") : QStringLiteral("storm_games_world"))));

    auto* source_label = new QLabel(tr("Download source"), this);
    source_label->setStyleSheet(
        QStringLiteral("font-weight: bold; font-size: 11px; color: %1;").arg(theme.text_secondary));
    root->addWidget(source_label);

    auto* source_row = new QHBoxLayout();
    source_row->setSpacing(8);
    gh_source_btn = new QPushButton(QStringLiteral("GitHub"), this);
    sgw_source_btn = new QPushButton(QStringLiteral("STORM GAMES WORLD"), this);
    gh_source_btn->setEnabled(has_gh);
    sgw_source_btn->setEnabled(has_sgw);
    source_row->addWidget(gh_source_btn, 1);
    source_row->addWidget(sgw_source_btn, 1);
    root->addLayout(source_row);

    auto apply_source_styles = [this, selected_source, has_gh, has_sgw, theme, acc, mirror_chip,
                                size_chip, info]() {
        auto style_btn = [theme, acc](QPushButton* btn, bool is_selected, bool available) {
            if (is_selected) {
                btn->setStyleSheet(
                    QStringLiteral("QPushButton { border: 1px solid %1; border-radius: 10px; "
                                   "padding: 8px 10px; font-weight: bold; "
                                   "background-color: rgba(%2, %3, %4, 42); color: %1; }")
                        .arg(acc.name())
                        .arg(acc.red())
                        .arg(acc.green())
                        .arg(acc.blue()));
            } else {
                btn->setStyleSheet(
                    QStringLiteral("QPushButton { border: 1px solid %1; border-radius: 10px; "
                                   "padding: 8px 10px; background-color: %2; color: %3; }")
                        .arg(theme.border, theme.surface_alt,
                             available ? theme.text_primary : theme.text_disabled));
            }
        };
        const bool is_gh = (*selected_source == QStringLiteral("github"));
        style_btn(gh_source_btn, is_gh, has_gh);
        style_btn(sgw_source_btn, !is_gh, has_sgw);
        mirror_chip->setText(is_gh ? QStringLiteral("GitHub") : QStringLiteral("STORM GAMES WORLD"));
        const std::uint64_t sz = is_gh
                                     ? (info.github_asset_size > 0 ? info.github_asset_size : info.asset_size)
                                     : (info.sgw_asset_size > 0 ? info.sgw_asset_size : info.asset_size);
        const QString sz_str = FormatArchiveSize(sz);
        size_chip->setText(sz_str);
        size_chip->setVisible(!sz_str.isEmpty());
    };
    apply_source_styles();

    connect(gh_source_btn, &QPushButton::clicked, this, [selected_source, apply_source_styles] {
        *selected_source = QStringLiteral("github");
        apply_source_styles();
    });
    connect(sgw_source_btn, &QPushButton::clicked, this, [selected_source, apply_source_styles] {
        *selected_source = QStringLiteral("storm_games_world");
        apply_source_styles();
    });

    download_progress = new QProgressBar(this);
    download_progress->setRange(0, 100);
    download_progress->setValue(0);
    download_progress->setVisible(false);
    root->addWidget(download_progress);

    download_status_label = new QLabel(this);
    download_status_label->setStyleSheet(
        QStringLiteral("font-size: 11px; color: %1;").arg(theme.text_secondary));
    download_status_label->setVisible(false);
    root->addWidget(download_status_label);

    download_btn = new QPushButton(tr("Update Now"), this);
    download_btn->setDefault(true);
    download_btn->setStyleSheet(
        QStringLiteral("QPushButton { border: none; border-radius: 12px; padding: 11px 16px; "
                       "font-weight: bold; font-size: 13px; background-color: %1; color: #07131A; }")
            .arg(acc.name()));
    connect(download_btn, &QPushButton::clicked, this,
            [this, selected_source, gh_url, sgw_url, gh_asset, sgw_asset, fallback_url,
             fallback_asset] {
                const bool use_gh = (*selected_source == QStringLiteral("github"));
                const QString chosen_url =
                    use_gh ? (gh_url.isEmpty() ? fallback_url : gh_url)
                           : (sgw_url.isEmpty() ? fallback_url : sgw_url);
                const QString chosen_asset =
                    use_gh ? (gh_asset.isEmpty() ? fallback_asset : gh_asset)
                           : (sgw_asset.isEmpty() ? fallback_asset : sgw_asset);
                const QString alt_url = use_gh ? sgw_url : gh_url;
                const QString alt_asset = use_gh ? sgw_asset : gh_asset;
#ifdef _WIN32
                if (!chosen_url.isEmpty() && !chosen_asset.isEmpty()) {
                    StartDownload(chosen_url, chosen_asset, alt_url, alt_asset);
                    return;
                }
#endif
                if (!chosen_url.isEmpty()) {
                    QDesktopServices::openUrl(QUrl(chosen_url));
                }
                accept();
            });
    root->addWidget(download_btn);

    cancel_download_btn = new QPushButton(tr("Cancel"), this);
    cancel_download_btn->setVisible(false);
    cancel_download_btn->setStyleSheet(
        QStringLiteral("QPushButton { border: 1px solid %1; border-radius: 10px; padding: 9px 12px; "
                       "background-color: %2; color: %3; }")
            .arg(theme.border, theme.surface_alt, theme.text_primary));
    connect(cancel_download_btn, &QPushButton::clicked, this, [this] {
        cancel_flag->store(true);
        reject();
    });
    bg_download_btn = new QPushButton(tr("Move to Background"), this);
    bg_download_btn->setVisible(false);
    bg_download_btn->setStyleSheet(
        QStringLiteral("QPushButton { border: 1px solid %1; border-radius: 10px; padding: 9px 12px; "
                       "background-color: %2; color: %3; }")
            .arg(theme.border, theme.surface_alt, theme.text_primary));
    connect(bg_download_btn, &QPushButton::clicked, this, [this] {
        detach_to_background = true;
        hide();
    });
    root->addWidget(bg_download_btn);
    root->addWidget(cancel_download_btn);

    auto* sec_row = new QHBoxLayout();
    sec_row->setSpacing(8);
    const QString sec_style =
        QStringLiteral("QPushButton { border: 1px solid %1; border-radius: 10px; padding: 9px 12px; "
                       "background-color: %2; color: %3; font-weight: 600; }")
            .arg(theme.border, theme.surface_alt, theme.text_primary);
    remind_later_btn = new QPushButton(tr("Remind Later"), this);
    remind_later_btn->setStyleSheet(sec_style);
    connect(remind_later_btn, &QPushButton::clicked, this, &QDialog::reject);

    skip_version_btn = new QPushButton(tr("Skip Version"), this);
    skip_version_btn->setStyleSheet(sec_style);
    connect(skip_version_btn, &QPushButton::clicked, this, [this, clean_new] {
        QSettings settings(QStringLiteral("STORM TEAM"), QStringLiteral("STORM 3DS"));
        settings.setValue(QStringLiteral("updates/skipped_version"), clean_new);
        reject();
    });

    sec_row->addWidget(remind_later_btn, 1);
    sec_row->addWidget(skip_version_btn, 1);
    root->addLayout(sec_row);

    auto* page_btn = new QPushButton(tr("Open Release Page"), this);
    page_btn->setFlat(true);
    page_btn->setStyleSheet(
        QStringLiteral("QPushButton { border: none; background: transparent; color: %1; "
                       "font-weight: 600; font-size: 12px; padding: 4px; }")
            .arg(acc.name()));
    connect(page_btn, &QPushButton::clicked, this,
            [selected_source, gh_page_url, sgw_page_url, fallback_page_url] {
                const bool use_gh = (*selected_source == QStringLiteral("github"));
                const QString target_page =
                    use_gh ? (gh_page_url.isEmpty() ? fallback_page_url : gh_page_url)
                           : (sgw_page_url.isEmpty() ? fallback_page_url : sgw_page_url);
                if (!target_page.isEmpty()) {
                    QDesktopServices::openUrl(QUrl(target_page));
                }
            });
    if (!gh_page_url.isEmpty() || !sgw_page_url.isEmpty() || !fallback_page_url.isEmpty()) {
        root->addWidget(page_btn, 0, Qt::AlignCenter);
    }
}

UpdateDialog::~UpdateDialog() {
    if (cancel_flag && !detach_to_background) {
        cancel_flag->store(true);
    }
}

void UpdateDialog::StartDownload(const QString& primary_url, const QString& primary_asset_name,
                                 const QString& fallback_url, const QString& fallback_asset_name) {
#ifndef _WIN32
    QDesktopServices::openUrl(QUrl(primary_url));
    accept();
    return;
#else
    download_btn->setVisible(false);
    remind_later_btn->setVisible(false);
    skip_version_btn->setVisible(false);
    gh_source_btn->setEnabled(false);
    sgw_source_btn->setEnabled(false);
    cancel_download_btn->setVisible(true);
    if (bg_download_btn) bg_download_btn->setVisible(true);
    download_progress->setRange(0, 100);
    download_progress->setValue(0);
    download_progress->setVisible(true);
    download_status_label->setText(tr("Downloading %1...").arg(primary_asset_name));
    download_status_label->setVisible(true);

    const QString clean_primary = QFileInfo(primary_asset_name).fileName();
    const QString clean_fallback = QFileInfo(fallback_asset_name).fileName();
    const QString dest_dir = QDir::tempPath();
    const auto flag = cancel_flag;
    QPointer<UpdateDialog> guard(this);
    auto last_sample_ms = std::make_shared<std::atomic<std::int64_t>>(0);
    auto last_sample_bytes = std::make_shared<std::atomic<std::uint64_t>>(0);
    auto speed_mb_s = std::make_shared<std::atomic<double>>(0.0);
    auto timer = std::make_shared<QElapsedTimer>();
    timer->start();

    (void)QtConcurrent::run([guard, primary_url, clean_primary, fallback_url, clean_fallback,
                              dest_dir, flag, last_sample_ms, last_sample_bytes, speed_mb_s,
                              timer]() {
        struct Candidate {
            QString url;
            QString file_name;
        };
        std::vector<Candidate> candidates;
        candidates.push_back({primary_url, clean_primary});
        if (!fallback_url.isEmpty() && !clean_fallback.isEmpty() && fallback_url != primary_url) {
            candidates.push_back({fallback_url, clean_fallback});
        }

        bool ok = false;
        std::wstring launched_dest;
        QString launched_name;
        QString launched_url;

        for (const auto& cand : candidates) {
            if (flag->load()) {
                break;
            }
            const QString dest_qpath = dest_dir + QLatin1Char('/') + cand.file_name;
            const std::wstring wurl = cand.url.toStdWString();
            const std::wstring wdest = QDir::toNativeSeparators(dest_qpath).toStdWString();
            const std::filesystem::path fpath(wdest);
            const bool dl_ok = DownloadFileWinHttp(
                wurl, wdest, flag,
                [guard, last_sample_ms, last_sample_bytes, speed_mb_s, timer](std::uint64_t done,
                                                                              std::uint64_t total) {
                    const std::int64_t now_ms = timer->elapsed();
                    const std::int64_t prev_ms = last_sample_ms->load();
                    if (prev_ms == 0) {
                        last_sample_ms->store(now_ms);
                        last_sample_bytes->store(done);
                    } else if (now_ms - prev_ms >= 350 && done >= last_sample_bytes->load()) {
                        const double dt = static_cast<double>(now_ms - prev_ms) / 1000.0;
                        const double db_mb =
                            static_cast<double>(done - last_sample_bytes->load()) / (1024.0 * 1024.0);
                        const double inst = dt > 0.0 ? (db_mb / dt) : 0.0;
                        const double prev_sp = speed_mb_s->load();
                        speed_mb_s->store(prev_sp <= 0.01 ? inst : (prev_sp * 0.65 + inst * 0.35));
                        last_sample_ms->store(now_ms);
                        last_sample_bytes->store(done);
                    }
                    const double cur_speed = speed_mb_s->load();
                    QMetaObject::invokeMethod(
                        guard,
                        [guard, done, total, cur_speed]() {
                            if (!guard) {
                                return;
                            }
                            if (total > 0) {
                                const int pct = static_cast<int>((done * 100) / total);
                                guard->download_progress->setRange(0, 100);
                                guard->download_progress->setValue(pct);
                                QString status =
                                    QStringLiteral("%1 / %2 MB   (%3%)")
                                        .arg(static_cast<double>(done) / (1024.0 * 1024.0), 0, 'f', 1)
                                        .arg(static_cast<double>(total) / (1024.0 * 1024.0), 0, 'f', 1)
                                        .arg(pct);
                                if (cur_speed > 0.05) {
                                    status += QStringLiteral("   %1 MB/s").arg(cur_speed, 0, 'f', 1);
                                }
                                guard->download_status_label->setText(status);
                            } else {
                                guard->download_progress->setRange(0, 0);
                            }
                        },
                        Qt::QueuedConnection);
                });
            if (dl_ok && VerifyDownloadedPayloadHeader(fpath, cand.file_name)) {
                ok = true;
                launched_dest = wdest;
                launched_name = cand.file_name;
                launched_url = cand.url;
                break;
            }
            std::error_code ec;
            std::filesystem::remove(fpath, ec);
            launched_url = cand.url;
        }

        QMetaObject::invokeMethod(
            guard,
            [guard, ok, launched_dest, launched_url, launched_name, primary_url, flag]() {
                if (!guard || flag->load()) {
                    return;
                }
                if (!ok) {
                    guard->download_progress->setVisible(false);
                    guard->cancel_download_btn->setVisible(false);
                    guard->download_btn->setVisible(true);
                    guard->remind_later_btn->setVisible(true);
                    guard->skip_version_btn->setVisible(true);
                    guard->gh_source_btn->setEnabled(guard->has_gh_source);
                    guard->sgw_source_btn->setEnabled(guard->has_sgw_source);
                    guard->download_status_label->setText(
                        tr("Direct download failed, opening browser..."));
                    QDesktopServices::openUrl(
                        QUrl(launched_url.isEmpty() ? primary_url : launched_url));
                    return;
                }
                guard->download_progress->setValue(100);
                if (launched_name.endsWith(QStringLiteral(".exe"), Qt::CaseInsensitive)) {
                    ShellExecuteW(nullptr, L"open", launched_dest.c_str(), nullptr, nullptr,
                                  SW_SHOWNORMAL);
                } else {
                    const std::wstring args = L"/select,\"" + launched_dest + L"\"";
                    ShellExecuteW(nullptr, L"open", L"explorer.exe", args.c_str(), nullptr,
                                  SW_SHOWNORMAL);
                }
                guard->accept();
            },
            Qt::QueuedConnection);
    });
#endif
}
