// Copyright 2026 STORM TEAM
// Licensed under GPLv2 or any later version

#include "citra_qt/storm_bezel_overlay.h"

#include <algorithm>
#include <cmath>
#include <mutex>
#include <QFileInfo>
#include <QFont>
#include <QFontMetricsF>
#include <QLinearGradient>
#include <QPainter>
#include <QPainterPath>
#include <QPixmap>
#include <QRadialGradient>
#include "common/settings.h"

namespace StormBezel {
namespace {

enum class ArtMode {
    ClassicSideArt,
    RetroArcade,
    Blueprint,
    CollectorCrimson,
    CarbonPro,
    CrystalSmoked,
    VintagePoster,
    Cyber1995,
    CustomPng,
};

struct SystemInfo {
    const char* id;
    const char* brand_top;
    const char* brand_bottom;
    const char* short_code;
    const char* default_style;
};

struct StylePalette {
    const char* key;
    const char* system_id; // nullptr for auto/custom
    ArtMode mode;
    QColor bg_top;
    QColor bg_mid;
    QColor bg_bottom;
    QColor ribbon_bg;
    QColor ribbon_border;
    QColor ribbon_text;
    QColor accent_primary;
    QColor accent_secondary;
    QColor hw_body;
    QColor hw_dark;
    QColor hw_highlight;
};

const SystemInfo kSystems[] = {
    {"3ds", "Nintendo", "3DS", "3DS", "bezel_3ds_classic"},
    {"new_3ds", "New Nintendo", "3DS", "NEW 3DS", "bezel_n3ds_classic"},
    {"2ds", "Nintendo", "2DS", "2DS", "bezel_2ds_classic"},
    {"new_2ds_xl", "New Nintendo", "2DS XL", "2DS XL", "bezel_n2dsxl_classic"},
    {"virtual_boy", "Nintendo", "VIRTUAL BOY", "VIRTUAL BOY", "bezel_vb_classic"},
};

const SystemInfo& FindSystemInfo(const std::string& id) {
    for (const auto& s : kSystems) {
        if (id == s.id) {
            return s;
        }
    }
    return kSystems[0];
}

const StylePalette kPalettes[] = {
    {"bezel_3ds_classic", "3ds", ArtMode::ClassicSideArt,
     QColor(0x13, 0x2C, 0x3C), QColor(0x0C, 0x1A, 0x24), QColor(0x07, 0x10, 0x18),
     QColor(0xDC, 0xE4, 0xEC), QColor(0x00, 0x9A, 0xC7), QColor(0x0D, 0x1B, 0x2A),
     QColor(0x00, 0xB4, 0xD8), QColor(0x38, 0xBD, 0xF8),
     QColor(0x12, 0x5A, 0x6F), QColor(0x09, 0x22, 0x2C), QColor(0x36, 0xA3, 0xBF)},

    {"bezel_3ds_arcade", "3ds", ArtMode::RetroArcade,
     QColor(0x1E, 0x13, 0x38), QColor(0x14, 0x0C, 0x28), QColor(0x09, 0x06, 0x16),
     QColor(0x11, 0x18, 0x27), QColor(0xEC, 0x48, 0x99), QColor(0xF8, 0xFA, 0xFC),
     QColor(0xEC, 0x48, 0x99), QColor(0x22, 0xD3, 0xEE),
     QColor(0x28, 0x1B, 0x4A), QColor(0x12, 0x0B, 0x24), QColor(0x63, 0x66, 0xF1)},

    {"bezel_3ds_blueprint", "3ds", ArtMode::Blueprint,
     QColor(0x0D, 0x32, 0x5A), QColor(0x0A, 0x27, 0x48), QColor(0x06, 0x1B, 0x35),
     QColor(0x0A, 0x25, 0x44), QColor(0x7D, 0xD3, 0xFC), QColor(0xE0, 0xF2, 0xFE),
     QColor(0x7D, 0xD3, 0xFC), QColor(0xBA, 0xE6, 0xFD),
     QColor(0x0E, 0x3A, 0x6A), QColor(0x07, 0x1E, 0x38), QColor(0x93, 0xC5, 0xFD)},

    {"bezel_3ds_crimson", "3ds", ArtMode::CollectorCrimson,
     QColor(0x47, 0x0D, 0x17), QColor(0x2B, 0x08, 0x0F), QColor(0x16, 0x04, 0x08),
     QColor(0xF3, 0xE8, 0xD2), QColor(0xD4, 0xAF, 0x37), QColor(0x2B, 0x08, 0x0F),
     QColor(0xE1, 0x1D, 0x48), QColor(0xF5, 0x9E, 0x0B),
     QColor(0x88, 0x13, 0x37), QColor(0x33, 0x06, 0x12), QColor(0xFB, 0x71, 0x85)},

    {"bezel_n3ds_classic", "new_3ds", ArtMode::ClassicSideArt,
     QColor(0x25, 0x28, 0x31), QColor(0x18, 0x1A, 0x22), QColor(0x0F, 0x10, 0x16),
     QColor(0xE5, 0xE7, 0xEB), QColor(0xE1, 0x1D, 0x48), QColor(0x11, 0x18, 0x27),
     QColor(0xEF, 0x44, 0x44), QColor(0x22, 0xC5, 0x5E),
     QColor(0x30, 0x34, 0x40), QColor(0x16, 0x18, 0x20), QColor(0x6B, 0x72, 0x80)},

    {"bezel_n3ds_carbon", "new_3ds", ArtMode::CarbonPro,
     QColor(0x19, 0x1B, 0x20), QColor(0x11, 0x13, 0x17), QColor(0x09, 0x0A, 0x0D),
     QColor(0x1F, 0x24, 0x2D), QColor(0x10, 0xB9, 0x81), QColor(0xEC, 0xFE, 0xFF),
     QColor(0x10, 0xB9, 0x81), QColor(0x38, 0xBD, 0xF8),
     QColor(0x23, 0x27, 0x30), QColor(0x0C, 0x0E, 0x12), QColor(0x4B, 0x55, 0x63)},

    {"bezel_n3ds_blueprint", "new_3ds", ArtMode::Blueprint,
     QColor(0x0C, 0x2E, 0x52), QColor(0x08, 0x22, 0x40), QColor(0x05, 0x18, 0x2F),
     QColor(0x09, 0x23, 0x40), QColor(0x38, 0xBD, 0xF8), QColor(0xE0, 0xF2, 0xFE),
     QColor(0x38, 0xBD, 0xF8), QColor(0xFA, 0xCC, 0x15),
     QColor(0x0E, 0x3A, 0x63), QColor(0x06, 0x1B, 0x32), QColor(0x7D, 0xD3, 0xFC)},

    {"bezel_2ds_classic", "2ds", ArtMode::ClassicSideArt,
     QColor(0x16, 0x25, 0x42), QColor(0x0E, 0x18, 0x2B), QColor(0x08, 0x0E, 0x1B),
     QColor(0xE2, 0xE8, 0xF0), QColor(0x25, 0x63, 0xEB), QColor(0x0F, 0x17, 0x2A),
     QColor(0x3B, 0x82, 0xF6), QColor(0xEF, 0x44, 0x44),
     QColor(0x1D, 0x4E, 0xD8), QColor(0x11, 0x18, 0x27), QColor(0x60, 0xA5, 0xFA)},

    {"bezel_2ds_crystal", "2ds", ArtMode::CrystalSmoked,
     QColor(0x1A, 0x2A, 0x35), QColor(0x10, 0x1C, 0x24), QColor(0x0A, 0x11, 0x18),
     QColor(0x1E, 0x29, 0x3B), QColor(0x67, 0xE8, 0xF9), QColor(0xEC, 0xFE, 0xFF),
     QColor(0x67, 0xE8, 0xF9), QColor(0xA5, 0xF3, 0xFC),
     QColor(0x27, 0x42, 0x54), QColor(0x10, 0x20, 0x2B), QColor(0x94, 0xA3, 0xB8)},

    {"bezel_2ds_retro", "2ds", ArtMode::VintagePoster,
     QColor(0x36, 0x2A, 0x20), QColor(0x24, 0x1B, 0x14), QColor(0x16, 0x10, 0x0C),
     QColor(0xF5, 0xEC, 0xE0), QColor(0xDC, 0x26, 0x26), QColor(0x1C, 0x19, 0x17),
     QColor(0xDC, 0x26, 0x26), QColor(0xF5, 0x9E, 0x0B),
     QColor(0x57, 0x44, 0x35), QColor(0x23, 0x19, 0x12), QColor(0xD6, 0xC2, 0xA8)},

    {"bezel_n2dsxl_classic", "new_2ds_xl", ArtMode::ClassicSideArt,
     QColor(0x11, 0x24, 0x2D), QColor(0x0B, 0x18, 0x20), QColor(0x06, 0x0E, 0x14),
     QColor(0xE2, 0xE8, 0xF0), QColor(0x06, 0xB6, 0xD4), QColor(0x0F, 0x17, 0x2A),
     QColor(0x06, 0xB6, 0xD4), QColor(0x22, 0xD3, 0xEE),
     QColor(0x18, 0x22, 0x2B), QColor(0x0A, 0x0F, 0x14), QColor(0x06, 0xB6, 0xD4)},

    {"bezel_n2dsxl_orange", "new_2ds_xl", ArtMode::ClassicSideArt,
     QColor(0x3B, 0x24, 0x15), QColor(0x24, 0x15, 0x0C), QColor(0x14, 0x0C, 0x07),
     QColor(0xF8, 0xFA, 0xFC), QColor(0xF9, 0x73, 0x16), QColor(0x1E, 0x29, 0x3B),
     QColor(0xF9, 0x73, 0x16), QColor(0xFB, 0x92, 0x3C),
     QColor(0xE2, 0xE8, 0xF0), QColor(0x94, 0xA3, 0xB8), QColor(0xF9, 0x73, 0x16)},

    {"bezel_n2dsxl_blueprint", "new_2ds_xl", ArtMode::Blueprint,
     QColor(0x0B, 0x35, 0x48), QColor(0x08, 0x28, 0x38), QColor(0x05, 0x1B, 0x27),
     QColor(0x07, 0x23, 0x30), QColor(0x22, 0xD3, 0xEE), QColor(0xEC, 0xFE, 0xFF),
     QColor(0x22, 0xD3, 0xEE), QColor(0x67, 0xE8, 0xF9),
     QColor(0x0E, 0x41, 0x58), QColor(0x06, 0x20, 0x2C), QColor(0x67, 0xE8, 0xF9)},

    {"bezel_vb_classic", "virtual_boy", ArtMode::ClassicSideArt,
     QColor(0x33, 0x06, 0x0A), QColor(0x1E, 0x04, 0x07), QColor(0x0F, 0x02, 0x03),
     QColor(0x18, 0x18, 0x1B), QColor(0xEF, 0x44, 0x44), QColor(0xFC, 0xA5, 0xA5),
     QColor(0xEF, 0x44, 0x44), QColor(0xF8, 0x71, 0x71),
     QColor(0xB9, 0x1C, 0x1C), QColor(0x18, 0x18, 0x1B), QColor(0xEF, 0x44, 0x44)},

    {"bezel_vb_cyber", "virtual_boy", ArtMode::Cyber1995,
     QColor(0x24, 0x03, 0x08), QColor(0x14, 0x02, 0x05), QColor(0x09, 0x01, 0x02),
     QColor(0x0F, 0x04, 0x07), QColor(0xFF, 0x1E, 0x42), QColor(0xFF, 0x55, 0x73),
     QColor(0xFF, 0x1E, 0x42), QColor(0xFF, 0x7A, 0x90),
     QColor(0x99, 0x1B, 0x1B), QColor(0x12, 0x03, 0x06), QColor(0xFF, 0x4D, 0x6A)},

    {"bezel_vb_blueprint", "virtual_boy", ArtMode::Blueprint,
     QColor(0x30, 0x08, 0x11), QColor(0x20, 0x05, 0x0B), QColor(0x12, 0x02, 0x06),
     QColor(0x1C, 0x04, 0x0A), QColor(0xFC, 0xA5, 0xA5), QColor(0xFE, 0xE2, 0xE2),
     QColor(0xF8, 0x71, 0x71), QColor(0xFC, 0xA5, 0xA5),
     QColor(0x4C, 0x0D, 0x1A), QColor(0x1D, 0x04, 0x09), QColor(0xFC, 0xA5, 0xA5)},
};

const StylePalette& ResolvePalette(const std::string& style_key, const std::string& active_system) {
    std::string target = style_key;
    if (target.empty() || target == "auto_system") {
        target = FindSystemInfo(active_system).default_style;
    }
    for (const auto& p : kPalettes) {
        if (target == p.key) {
            return p;
        }
    }
    return kPalettes[0];
}

QColor WithAlpha(QColor c, qreal a) {
    c.setAlphaF(std::clamp<qreal>(a, 0.0, 1.0));
    return c;
}

QPixmap LoadCachedCustomPixmap(const std::string& path) {
    static std::mutex cache_mutex;
    static std::string cached_path;
    static qint64 cached_mtime = 0;
    static QPixmap cached_pixmap;

    if (path.empty()) {
        return {};
    }
    const QString qpath = QString::fromStdString(path);
    const QFileInfo fi(qpath);
    if (!fi.exists() || !fi.isFile()) {
        return {};
    }
    const qint64 mtime = fi.lastModified().toMSecsSinceEpoch();
    std::scoped_lock lock{cache_mutex};
    if (cached_path == path && cached_mtime == mtime && !cached_pixmap.isNull()) {
        return cached_pixmap;
    }
    QPixmap loaded(qpath);
    if (!loaded.isNull()) {
        cached_path = path;
        cached_mtime = mtime;
        cached_pixmap = loaded;
    }
    return loaded;
}

void DrawDpad(QPainter& p, const QPointF& c, qreal arm, const QColor& fill, const QColor& stroke) {
    const qreal t = arm * 0.36;
    p.setPen(Qt::NoPen);
    p.setBrush(fill);
    p.drawRoundedRect(QRectF(c.x() - arm, c.y() - t, arm * 2.0, t * 2.0), t * 0.35, t * 0.35);
    p.drawRoundedRect(QRectF(c.x() - t, c.y() - arm, t * 2.0, arm * 2.0), t * 0.35, t * 0.35);
    p.setBrush(Qt::NoBrush);
    p.setPen(QPen(stroke, std::max<qreal>(1.0, t * 0.15)));
    p.drawEllipse(c, t * 0.55, t * 0.55);
}

void DrawAbxy(QPainter& p, const QPointF& c, qreal spread, bool sfc, const QColor& accent,
              const QColor& dark, qreal alpha) {
    const qreal r = std::max<qreal>(3.0, spread * 0.38);
    const QPointF pts[4] = {
        {c.x(), c.y() - spread},
        {c.x() + spread, c.y()},
        {c.x(), c.y() + spread},
        {c.x() - spread, c.y()},
    };
    const QColor fills[4] = {
        sfc ? QColor(0x25, 0x63, 0xEB) : dark,
        sfc ? QColor(0xDC, 0x26, 0x26) : accent,
        sfc ? QColor(0xEA, 0xB3, 0x08) : dark,
        sfc ? QColor(0x16, 0xA3, 0x4A) : dark,
    };
    for (int i = 0; i < 4; ++i) {
        p.setBrush(WithAlpha(fills[i], 0.92 * alpha));
        p.setPen(QPen(WithAlpha(Qt::white, 0.35 * alpha), std::max<qreal>(0.8, r * 0.16)));
        p.drawEllipse(pts[i], r, r);
    }
}

void DrawArtPattern(QPainter& p, qreal w, qreal h, const StylePalette& pal, qreal alpha) {
    const qreal step = std::max<qreal>(16.0, std::min(w, h) * 0.045);
    switch (pal.mode) {
    case ArtMode::Blueprint: {
        const QPen minor_pen(WithAlpha(pal.accent_primary, 0.11 * alpha), 0.8);
        const QPen major_pen(WithAlpha(pal.accent_primary, 0.24 * alpha), 1.3);
        int col = 0;
        for (qreal x = 0; x <= w; x += step, ++col) {
            p.setPen(col % 4 == 0 ? major_pen : minor_pen);
            p.drawLine(QPointF(x, 0), QPointF(x, h));
        }
        int row = 0;
        for (qreal y = 0; y <= h; y += step, ++row) {
            p.setPen(row % 4 == 0 ? major_pen : minor_pen);
            p.drawLine(QPointF(0, y), QPointF(w, y));
        }
        break;
    }
    case ArtMode::RetroArcade: {
        const qreal gap = std::max<qreal>(4.0, h * 0.012);
        p.setPen(QPen(WithAlpha(Qt::black, 0.24 * alpha), gap * 0.4));
        for (qreal y = 0; y < h; y += gap) {
            p.drawLine(QPointF(0, y), QPointF(w, y));
        }
        p.setPen(QPen(WithAlpha(pal.accent_primary, 0.28 * alpha), std::max<qreal>(3.0, std::min(w, h) * 0.014)));
        p.drawLine(QPointF(0, h * 0.18), QPointF(w * 0.25, 0));
        p.setPen(QPen(WithAlpha(pal.accent_secondary, 0.28 * alpha), std::max<qreal>(3.0, std::min(w, h) * 0.014)));
        p.drawLine(QPointF(w * 0.75, h), QPointF(w, h * 0.82));
        break;
    }
    case ArtMode::CarbonPro: {
        const qreal diag = std::max<qreal>(12.0, std::min(w, h) * 0.028);
        for (qreal d = -h; d < w + h; d += diag) {
            p.setPen(QPen(WithAlpha(Qt::white, 0.055 * alpha), diag * 0.22));
            p.drawLine(QPointF(d, 0), QPointF(d + h, h));
            p.setPen(QPen(WithAlpha(Qt::black, 0.20 * alpha), diag * 0.22));
            p.drawLine(QPointF(d + diag * 0.5, 0), QPointF(d - h + diag * 0.5, h));
        }
        break;
    }
    case ArtMode::CrystalSmoked: {
        QLinearGradient sheen(0, 0, w, h);
        sheen.setColorAt(0.0, WithAlpha(Qt::white, 0.14 * alpha));
        sheen.setColorAt(0.4, Qt::transparent);
        sheen.setColorAt(0.65, WithAlpha(pal.accent_primary, 0.12 * alpha));
        sheen.setColorAt(1.0, Qt::transparent);
        p.fillRect(QRectF(0, 0, w, h), sheen);
        break;
    }
    case ArtMode::VintagePoster: {
        p.setPen(Qt::NoPen);
        p.setBrush(WithAlpha(pal.hw_highlight, 0.12 * alpha));
        const qreal r = std::max<qreal>(1.2, step * 0.08);
        for (qreal y = step * 0.5; y < h; y += step) {
            for (qreal x = step * 0.5; x < w; x += step) {
                p.drawEllipse(QPointF(x, y), r, r);
            }
        }
        break;
    }
    case ArtMode::Cyber1995: {
        const qreal horizon = h * 0.52;
        p.setPen(QPen(WithAlpha(pal.accent_primary, 0.28 * alpha), 1.2));
        for (int i = 0; i <= 8; ++i) {
            const qreal t = static_cast<qreal>(i) / 8.0;
            const qreal y = horizon + (h - horizon) * t * t;
            p.drawLine(QPointF(0, y), QPointF(w, y));
        }
        for (int i = -6; i <= 6; ++i) {
            const qreal xb = w * 0.5 + static_cast<qreal>(i) * (w * 0.16);
            p.drawLine(QPointF(w * 0.5, horizon), QPointF(xb, h));
        }
        break;
    }
    case ArtMode::CollectorCrimson: {
        const qreal inset = std::max<qreal>(6.0, std::min(w, h) * 0.02);
        p.setBrush(Qt::NoBrush);
        p.setPen(QPen(WithAlpha(pal.accent_secondary, 0.30 * alpha), 1.5));
        p.drawRect(QRectF(inset, inset, w - inset * 2.0, h - inset * 2.0));
        break;
    }
    default: {
        QRadialGradient glow(w * 0.5, h * 0.5, std::max(w, h) * 0.72);
        glow.setColorAt(0.0, WithAlpha(pal.accent_primary, 0.14 * alpha));
        glow.setColorAt(1.0, Qt::transparent);
        p.fillRect(QRectF(0, 0, w, h), glow);
        break;
    }
    }
}

void DrawVerticalRibbon(QPainter& p, const StylePalette& pal, const SystemInfo& sys, qreal x,
                        qreal width, qreal h, bool ccw, qreal alpha) {
    QLinearGradient rg(x, 0, x, h);
    rg.setColorAt(0.0, WithAlpha(pal.ribbon_bg, 0.92 * alpha));
    rg.setColorAt(0.5, WithAlpha(pal.ribbon_bg, 0.78 * alpha));
    rg.setColorAt(1.0, WithAlpha(pal.ribbon_bg, 0.92 * alpha));
    p.fillRect(QRectF(x, 0, width, h), rg);

    const qreal bw = std::max<qreal>(1.2, width * 0.055);
    p.setPen(QPen(WithAlpha(pal.ribbon_border, 0.85 * alpha), bw));
    p.drawLine(QPointF(x, 0), QPointF(x, h));
    p.drawLine(QPointF(x + width, 0), QPointF(x + width, h));

    const qreal cx = x + width * 0.5;
    const qreal cy = h * 0.34;
    const qreal pill_w = width * 0.62;
    const qreal pill_h = std::min(h * 0.34, width * 3.1);
    p.setPen(Qt::NoPen);
    p.setBrush(WithAlpha(pal.ribbon_border, 0.94 * alpha));
    p.drawRoundedRect(QRectF(cx - pill_w * 0.5, cy - pill_h * 0.5, pill_w, pill_h), pill_w * 0.5,
                      pill_w * 0.5);
    p.setBrush(Qt::NoBrush);
    p.setPen(QPen(WithAlpha(Qt::white, 0.92 * alpha), std::max<qreal>(1.0, width * 0.04)));
    p.drawRoundedRect(QRectF(cx - pill_w * 0.42, cy - pill_h * 0.46, pill_w * 0.84, pill_h * 0.92),
                      pill_w * 0.42, pill_w * 0.42);

    // Rotated Nintendo brand inside pill
    p.save();
    p.translate(cx, cy);
    p.rotate(ccw ? -90.0 : 90.0);
    QFont bf(QStringLiteral("Segoe UI"), 10, QFont::Bold);
    bf.setPixelSize(static_cast<int>(std::clamp<qreal>(width * 0.28, 8.0, 18.0)));
    p.setFont(bf);
    p.setPen(WithAlpha(Qt::white, alpha));
    p.drawText(QRectF(-pill_h * 0.5, -pill_w * 0.5, pill_h, pill_w), Qt::AlignCenter,
               QString::fromLatin1(sys.brand_top));
    p.restore();

    // Rotated System Name below pill
    const qreal sub_cy = h * 0.68;
    p.save();
    p.translate(cx, sub_cy);
    p.rotate(ccw ? -90.0 : 90.0);
    QFont sf(QStringLiteral("Segoe UI"), 9, QFont::Bold);
    sf.setPixelSize(static_cast<int>(std::clamp<qreal>(width * 0.24, 7.0, 16.0)));
    sf.setLetterSpacing(QFont::PercentageSpacing, 108.0);
    p.setFont(sf);
    p.setPen(WithAlpha(pal.ribbon_text, alpha));
    p.drawText(QRectF(-h * 0.28, -width * 0.5, h * 0.56, width), Qt::AlignCenter,
               QString::fromLatin1(sys.brand_bottom));
    p.restore();
}

void DrawLeftControllerArt(QPainter& p, const StylePalette& pal, const SystemInfo& sys, qreal art_w,
                           qreal h, qreal alpha) {
    const qreal cx = art_w * 0.45;
    const qreal cy = h * 0.56;
    const qreal bw = art_w * 1.15;
    const qreal bh = h * 0.72;
    const qreal rad = bw * 0.16;

    p.save();
    p.translate(cx, cy);
    p.rotate(-12.0);
    p.setPen(Qt::NoPen);
    p.setBrush(WithAlpha(Qt::black, 0.42 * alpha));
    p.drawRoundedRect(QRectF(-bw * 0.52 + 4.0, -bh * 0.48 + 6.0, bw, bh), rad, rad);

    QLinearGradient bg(-bw * 0.5, -bh * 0.5, bw * 0.5, bh * 0.5);
    bg.setColorAt(0.0, WithAlpha(pal.hw_highlight, 0.90 * alpha));
    bg.setColorAt(0.5, WithAlpha(pal.hw_body, 0.95 * alpha));
    bg.setColorAt(1.0, WithAlpha(pal.hw_dark, 0.95 * alpha));
    p.setBrush(bg);
    p.setPen(QPen(WithAlpha(pal.accent_primary, 0.45 * alpha), std::max<qreal>(1.2, art_w * 0.025)));
    p.drawRoundedRect(QRectF(-bw * 0.55, -bh * 0.5, bw, bh), rad, rad);

    if (std::string(sys.id) == "virtual_boy") {
        const qreal pr = std::min(art_w, h) * 0.22;
        p.setPen(Qt::NoPen);
        p.setBrush(WithAlpha(pal.hw_dark, 0.92 * alpha));
        p.drawEllipse(QPointF(0, -bh * 0.12), pr * 1.15, pr * 1.15);
        DrawDpad(p, QPointF(0, -bh * 0.12), pr * 0.85, WithAlpha(pal.accent_primary, 0.9 * alpha),
                 WithAlpha(pal.hw_dark, alpha));
        p.setPen(Qt::NoPen);
        p.setBrush(WithAlpha(pal.accent_primary, 0.85 * alpha));
        p.drawRoundedRect(QRectF(-pr * 0.65, bh * 0.14, pr * 1.3, pr * 0.34), pr * 0.17, pr * 0.17);
    } else {
        const qreal cr = std::max<qreal>(6.0, std::min(art_w * 0.28, h * 0.11));
        const QPointF cc(bw * 0.04, -bh * 0.18);
        p.setPen(Qt::NoPen);
        p.setBrush(WithAlpha(pal.hw_dark, 0.85 * alpha));
        p.drawEllipse(cc, cr * 1.24, cr * 1.24);
        QRadialGradient cg(cc.x() - cr * 0.25, cc.y() - cr * 0.25, cr * 1.4);
        cg.setColorAt(0.0, WithAlpha(pal.hw_highlight, 0.95 * alpha));
        cg.setColorAt(1.0, WithAlpha(pal.hw_body, 0.95 * alpha));
        p.setBrush(cg);
        p.drawEllipse(cc, cr, cr);
        p.setBrush(Qt::NoBrush);
        p.setPen(QPen(WithAlpha(pal.accent_primary, 0.5 * alpha), std::max<qreal>(1.0, cr * 0.09)));
        p.drawEllipse(cc, cr * 0.68, cr * 0.68);
        DrawDpad(p, QPointF(bw * 0.04, bh * 0.16), cr * 0.95, WithAlpha(pal.hw_dark, 0.95 * alpha),
                 WithAlpha(pal.hw_highlight, 0.5 * alpha));
        p.setPen(Qt::NoPen);
        p.setBrush(WithAlpha(pal.accent_primary, 0.95 * alpha));
        p.drawEllipse(QPointF(-bw * 0.22, bh * 0.36), std::max<qreal>(2.0, cr * 0.16),
                      std::max<qreal>(2.0, cr * 0.16));
    }
    p.restore();
}

void DrawRightConsoleArt(QPainter& p, const StylePalette& pal, const SystemInfo& sys,
                         qreal start_x, qreal art_w, qreal h, qreal alpha) {
    const qreal cx = start_x + art_w * 0.55;
    const qreal cy = h * 0.55;
    const qreal bw = art_w * 1.15;
    const qreal bh = h * 0.72;
    const qreal rad = bw * 0.15;

    p.save();
    p.translate(cx, cy);
    p.rotate(11.0);
    p.setPen(Qt::NoPen);
    p.setBrush(WithAlpha(Qt::black, 0.42 * alpha));
    p.drawRoundedRect(QRectF(-bw * 0.48 - 4.0, -bh * 0.48 + 6.0, bw, bh), rad, rad);

    QLinearGradient bg(-bw * 0.5, -bh * 0.5, bw * 0.5, bh * 0.5);
    bg.setColorAt(0.0, WithAlpha(pal.hw_body, 0.96 * alpha));
    bg.setColorAt(1.0, WithAlpha(pal.hw_dark, 0.96 * alpha));
    p.setBrush(bg);
    p.setPen(QPen(WithAlpha(pal.accent_primary, 0.5 * alpha), std::max<qreal>(1.2, art_w * 0.025)));
    p.drawRoundedRect(QRectF(-bw * 0.45, -bh * 0.5, bw, bh), rad, rad);

    const std::string sid(sys.id);
    if (sid == "virtual_boy") {
        const qreal vw = bw * 0.78;
        const qreal vh = bh * 0.34;
        p.setPen(Qt::NoPen);
        p.setBrush(WithAlpha(pal.accent_primary, 0.9 * alpha));
        p.drawRoundedRect(QRectF(-vw * 0.42, -bh * 0.34, vw, vh), vh * 0.25, vh * 0.25);
        p.setBrush(WithAlpha(QColor(0x0A, 0x0A, 0x0D), 0.95 * alpha));
        p.drawRoundedRect(QRectF(-vw * 0.32, -bh * 0.26, vw * 0.64, vh * 0.52), vh * 0.2, vh * 0.2);
        QPen leg_pen(WithAlpha(QColor(0xCB, 0xD5, 0xE1), 0.85 * alpha),
                     std::max<qreal>(2.5, art_w * 0.06), Qt::SolidLine, Qt::RoundCap);
        p.setPen(leg_pen);
        p.drawLine(QPointF(-vw * 0.10, 0), QPointF(-vw * 0.28, bh * 0.36));
        p.drawLine(QPointF(vw * 0.10, 0), QPointF(vw * 0.26, bh * 0.36));
    } else if (sid == "new_2ds_xl") {
        const qreal top_y = -bh * 0.38;
        const qreal sh = (bh * 0.34) / 8.0;
        p.setPen(QPen(WithAlpha(pal.hw_highlight, 0.38 * alpha), std::max<qreal>(1.2, sh * 0.34)));
        for (int i = 0; i < 8; ++i) {
            p.drawLine(QPointF(-bw * 0.35, top_y + i * sh), QPointF(bw * 0.35, top_y + i * sh));
        }
        DrawAbxy(p, QPointF(-bw * 0.04, bh * 0.16),
                 std::max<qreal>(5.0, std::min(art_w * 0.22, h * 0.085)), false,
                 pal.accent_primary, pal.hw_dark, alpha);
    } else if (sid == "new_3ds") {
        const qreal cr = std::max<qreal>(3.5, std::min(art_w, h) * 0.06);
        p.setPen(Qt::NoPen);
        p.setBrush(WithAlpha(pal.hw_highlight, 0.9 * alpha));
        p.drawEllipse(QPointF(-bw * 0.12, -bh * 0.20), cr, cr);
        DrawAbxy(p, QPointF(-bw * 0.04, bh * 0.06),
                 std::max<qreal>(5.0, std::min(art_w * 0.24, h * 0.09)), true,
                 pal.accent_primary, pal.hw_dark, alpha);
    } else {
        p.setPen(Qt::NoPen);
        p.setBrush(WithAlpha(pal.accent_primary, 0.72 * alpha));
        p.drawRoundedRect(QRectF(-bw * 0.32, -bh * 0.32, std::max<qreal>(4.0, bw * 0.09), bh * 0.24),
                          4.0, 4.0);
        DrawAbxy(p, QPointF(-bw * 0.04, bh * 0.06),
                 std::max<qreal>(5.0, std::min(art_w * 0.24, h * 0.09)), false,
                 pal.accent_primary, pal.hw_dark, alpha);
    }
    p.restore();
}

} // namespace

const std::vector<StyleDescriptor>& GetStyleDescriptors() {
    static const std::vector<StyleDescriptor> kDescriptors = {
        {"auto_system", "Auto (By Active System)"},
        {"bezel_3ds_classic", "Nintendo 3DS - Classic Side-Art"},
        {"bezel_3ds_arcade", "Nintendo 3DS - Retro Arcade"},
        {"bezel_3ds_blueprint", "Nintendo 3DS - Hardware Blueprint"},
        {"bezel_3ds_crimson", "Nintendo 3DS - Flame Red Collector"},
        {"bezel_n3ds_classic", "New Nintendo 3DS - Classic Side-Art (SFC)"},
        {"bezel_n3ds_carbon", "New Nintendo 3DS - Carbon Pro"},
        {"bezel_n3ds_blueprint", "New Nintendo 3DS - Hardware Blueprint"},
        {"bezel_2ds_classic", "Nintendo 2DS - Classic Side-Art"},
        {"bezel_2ds_crystal", "Nintendo 2DS - Crystal Smoked"},
        {"bezel_2ds_retro", "Nintendo 2DS - Vintage Print"},
        {"bezel_n2dsxl_classic", "New Nintendo 2DS XL - Classic Side-Art"},
        {"bezel_n2dsxl_orange", "New Nintendo 2DS XL - White and Orange"},
        {"bezel_n2dsxl_blueprint", "New Nintendo 2DS XL - Hardware Blueprint"},
        {"bezel_vb_classic", "Nintendo Virtual Boy - Classic Side-Art"},
        {"bezel_vb_cyber", "Nintendo Virtual Boy - 1995 Cyber Grid"},
        {"bezel_vb_blueprint", "Nintendo Virtual Boy - Optical Blueprint"},
        {"bezel_custom_png", "Custom PNG Bezel"},
    };
    return kDescriptors;
}

std::string DetectActiveSystem(bool is_virtual_boy) {
    if (is_virtual_boy) {
        return "virtual_boy";
    }
    const s32 model = Settings::values.console_model.GetValue();
    switch (model) {
    case 5:
        return "new_2ds_xl";
    case 3:
        return "2ds";
    case 2:
    case 4:
        return "new_3ds";
    case 0:
    case 1:
        return "3ds";
    default:
        return Settings::values.is_new_3ds.GetValue() ? "new_3ds" : "3ds";
    }
}

void PaintBezel(QPainter& painter, int w_int, int h_int, const std::vector<QRectF>& screens,
                const std::string& style_key, const std::string& active_system,
                int opacity_percent, const std::string& custom_png_path) {
    if (w_int <= 2 || h_int <= 2) {
        return;
    }
    const qreal w = static_cast<qreal>(w_int);
    const qreal h = static_cast<qreal>(h_int);
    const qreal alpha = std::clamp<qreal>(static_cast<qreal>(opacity_percent) / 100.0, 0.30, 1.0);

    const StylePalette& pal = ResolvePalette(style_key, active_system);
    const SystemInfo& sys = FindSystemInfo(pal.system_id ? std::string(pal.system_id) : active_system);

    painter.save();
    painter.setRenderHint(QPainter::Antialiasing, true);
    painter.setRenderHint(QPainter::TextAntialiasing, true);
    painter.setRenderHint(QPainter::SmoothPixmapTransform, true);

    // Exact cutout around active game screens so zero game pixels are ever covered
    QPainterPath outer_path;
    outer_path.addRect(QRectF(0, 0, w, h));
    QPainterPath cutout_path;
    for (const auto& r : screens) {
        if (r.width() > 1.0 && r.height() > 1.0) {
            cutout_path.addRoundedRect(r, 2.0, 2.0);
        }
    }
    const QPainterPath frame_clip = outer_path.subtracted(cutout_path);
    painter.setClipPath(frame_clip);

    // Custom PNG bezel support
    if (style_key == "bezel_custom_png") {
        const QPixmap custom = LoadCachedCustomPixmap(custom_png_path);
        if (!custom.isNull()) {
            painter.setOpacity(alpha);
            painter.drawPixmap(QRect(0, 0, w_int, h_int), custom);
            painter.restore();
            return;
        }
    }

    // 1. Studio backdrop gradient
    QLinearGradient bg(0, 0, 0, h);
    bg.setColorAt(0.0, WithAlpha(pal.bg_top, alpha));
    bg.setColorAt(0.5, WithAlpha(pal.bg_mid, alpha));
    bg.setColorAt(1.0, WithAlpha(pal.bg_bottom, alpha));
    painter.fillRect(QRectF(0, 0, w, h), bg);

    // 2. Art mode texture
    DrawArtPattern(painter, w, h, pal, alpha);

    qreal union_left = w * 0.18;
    qreal union_right = w * 0.82;
    qreal union_top = h * 0.14;
    qreal union_bottom = h * 0.86;
    if (!screens.empty()) {
        union_left = screens[0].left();
        union_right = screens[0].right();
        union_top = screens[0].top();
        union_bottom = screens[0].bottom();
        for (const auto& r : screens) {
            union_left = std::min(union_left, r.left());
            union_right = std::max(union_right, r.right());
            union_top = std::min(union_top, r.top());
            union_bottom = std::max(union_bottom, r.bottom());
        }
    }

    const bool is_landscape = (w >= h);
    if (is_landscape) {
        const qreal left_w = std::max<qreal>(0.0, union_left);
        const qreal right_w = std::max<qreal>(0.0, w - union_right);

        if (left_w >= 20.0) {
            const qreal ribbon_w = std::clamp<qreal>(left_w * 0.34, 16.0, std::min<qreal>(62.0, left_w * 0.55));
            const qreal art_w = std::max<qreal>(0.0, left_w - ribbon_w);
            if (art_w >= 12.0) {
                DrawLeftControllerArt(painter, pal, sys, art_w, h, alpha);
            }
            DrawVerticalRibbon(painter, pal, sys, left_w - ribbon_w, ribbon_w, h, true, alpha);
        }
        if (right_w >= 20.0) {
            const qreal ribbon_w = std::clamp<qreal>(right_w * 0.34, 16.0, std::min<qreal>(62.0, right_w * 0.55));
            const qreal art_w = std::max<qreal>(0.0, right_w - ribbon_w);
            if (art_w >= 12.0) {
                DrawRightConsoleArt(painter, pal, sys, union_right + ribbon_w, art_w, h, alpha);
            }
            DrawVerticalRibbon(painter, pal, sys, union_right, ribbon_w, h, false, alpha);
        }
    } else {
        // Vertical auto-adaptation: top brand banner, center hinge strip, subtle bottom art deck
        if (union_top >= 20.0) {
            const qreal bh = std::clamp<qreal>(union_top * 0.56, 16.0, 44.0);
            const qreal bw = std::clamp<qreal>(w * 0.76, 90.0, w - 16.0);
            const qreal bx = (w - bw) * 0.5;
            const qreal by = (union_top - bh) * 0.5;
            painter.setBrush(WithAlpha(pal.ribbon_bg, 0.92 * alpha));
            painter.setPen(QPen(WithAlpha(pal.ribbon_border, 0.92 * alpha), std::max<qreal>(1.2, bh * 0.07)));
            painter.drawRoundedRect(QRectF(bx, by, bw, bh), bh * 0.5, bh * 0.5);

            QFont tf(QStringLiteral("Segoe UI"), 10, QFont::Bold);
            tf.setPixelSize(static_cast<int>(std::clamp<qreal>(bh * 0.52, 9.0, 18.0)));
            painter.setFont(tf);
            painter.setPen(WithAlpha(pal.ribbon_text, alpha));
            painter.drawText(QRectF(bx, by, bw, bh), Qt::AlignCenter,
                             QString::fromLatin1(sys.brand_top) + QLatin1Char(' ') +
                                 QString::fromLatin1(sys.brand_bottom));
        }

        if (screens.size() >= 2) {
            std::vector<QRectF> sorted = screens;
            std::sort(sorted.begin(), sorted.end(),
                      [](const QRectF& a, const QRectF& b) { return a.top() < b.top(); });
            const qreal gap_top = sorted[0].bottom();
            const qreal gap_bottom = sorted[1].top();
            const qreal gap_h = gap_bottom - gap_top;
            if (gap_h >= 8.0) {
                QLinearGradient hg(0, gap_top, 0, gap_bottom);
                hg.setColorAt(0.0, WithAlpha(pal.hw_dark, 0.90 * alpha));
                hg.setColorAt(0.5, WithAlpha(pal.hw_highlight, 0.52 * alpha));
                hg.setColorAt(1.0, WithAlpha(pal.hw_dark, 0.90 * alpha));
                painter.fillRect(QRectF(0, gap_top, w, gap_h), hg);
                const qreal bar_w = w * 0.34;
                painter.setPen(Qt::NoPen);
                painter.setBrush(WithAlpha(pal.accent_primary, 0.65 * alpha));
                painter.drawRoundedRect(QRectF((w - bar_w) * 0.5, gap_top + gap_h * 0.38, bar_w,
                                               std::max<qreal>(2.0, gap_h * 0.24)),
                                        4.0, 4.0);
            }
        }

        const qreal bottom_h = std::max<qreal>(0.0, h - union_bottom);
        if (bottom_h >= 24.0) {
            const qreal deck_y = union_bottom + bottom_h * 0.14;
            const qreal deck_h = bottom_h * 0.72;
            const qreal es = std::clamp<qreal>(std::min(w * 0.13, deck_h * 0.36), 8.0, 38.0);
            DrawDpad(painter, QPointF(w * 0.18, deck_y + deck_h * 0.5), es,
                     WithAlpha(pal.hw_highlight, 0.22 * alpha),
                     WithAlpha(pal.accent_primary, 0.30 * alpha));
            DrawAbxy(painter, QPointF(w * 0.82, deck_y + deck_h * 0.5), es * 0.72,
                     std::string(sys.id) == "new_3ds", pal.accent_primary, pal.hw_highlight,
                     0.32 * alpha);
            const qreal ph = std::max<qreal>(12.0, std::min<qreal>(24.0, deck_h * 0.28));
            const qreal pw = std::min<qreal>(w * 0.42, 180.0);
            const qreal px = (w - pw) * 0.5;
            const qreal py = h - ph - std::max<qreal>(6.0, bottom_h * 0.08);
            painter.setBrush(WithAlpha(pal.ribbon_bg, 0.25 * alpha));
            painter.setPen(QPen(WithAlpha(pal.accent_primary, 0.45 * alpha), 1.0));
            painter.drawRoundedRect(QRectF(px, py, pw, ph), ph * 0.5, ph * 0.5);
            QFont cf(QStringLiteral("Segoe UI"), 9, QFont::Bold);
            cf.setPixelSize(static_cast<int>(std::clamp<qreal>(ph * 0.56, 8.0, 13.0)));
            painter.setFont(cf);
            painter.setPen(WithAlpha(pal.accent_primary, 0.85 * alpha));
            painter.drawText(QRectF(px, py, pw, ph), Qt::AlignCenter,
                             QString::fromLatin1(sys.short_code));
        }

        const qreal rail_w = std::max<qreal>(2.0, w * 0.012);
        painter.fillRect(QRectF(0, 0, rail_w, h), WithAlpha(pal.accent_primary, 0.28 * alpha));
        painter.fillRect(QRectF(w - rail_w, 0, rail_w, h), WithAlpha(pal.accent_primary, 0.28 * alpha));
    }

    // Crisp outer rim framing each game screen
    painter.setClipping(false);
    const qreal rim = std::max<qreal>(1.5, std::min(w, h) * 0.004);
    for (const auto& r : screens) {
        if (r.width() <= 1.0 || r.height() <= 1.0) {
            continue;
        }
        painter.setBrush(Qt::NoBrush);
        painter.setPen(QPen(WithAlpha(pal.hw_dark, 0.85 * alpha), rim * 1.4));
        painter.drawRoundedRect(r.adjusted(-rim, -rim, rim, rim), rim * 1.5, rim * 1.5);
        painter.setPen(QPen(WithAlpha(pal.accent_primary, 0.42 * alpha), std::max<qreal>(1.0, rim * 0.55)));
        painter.drawRoundedRect(r.adjusted(-rim * 1.8, -rim * 1.8, rim * 1.8, rim * 1.8), rim * 2.0,
                                rim * 2.0);
    }

    painter.restore();
}

BezelOverlayWindow::BezelOverlayWindow(QWidget* owner_window)
    : QWidget(owner_window, Qt::Tool | Qt::FramelessWindowHint | Qt::WindowTransparentForInput |
                                Qt::WindowDoesNotAcceptFocus) {
    setAttribute(Qt::WA_TranslucentBackground, true);
    setAttribute(Qt::WA_TransparentForMouseEvents, true);
    setAttribute(Qt::WA_ShowWithoutActivating, true);
    setAttribute(Qt::WA_NoSystemBackground, true);
    setFocusPolicy(Qt::NoFocus);
    hide();
}

void BezelOverlayWindow::SyncToTarget(QWidget* target, const std::vector<QRectF>& logical_screens,
                                      bool is_virtual_boy) {
    if (!target || !Settings::values.bezel_enabled.GetValue() || !target->isVisible() ||
        target->width() <= 2 || target->height() <= 2 || logical_screens.empty()) {
        HideOverlay();
        return;
    }
    if (QWidget* top_win = target->window()) {
        if (!top_win->isVisible() || top_win->isMinimized()) {
            HideOverlay();
            return;
        }
    }

    screen_rects = logical_screens;
    virtual_boy = is_virtual_boy;

    const QPoint global_top_left = target->mapToGlobal(QPoint(0, 0));
    const QRect target_geo(global_top_left, target->size());
    if (geometry() != target_geo) {
        setGeometry(target_geo);
    }
    if (!isVisible()) {
        show();
    }
    update();
}

void BezelOverlayWindow::HideOverlay() {
    if (isVisible()) {
        hide();
    }
}

void BezelOverlayWindow::paintEvent(QPaintEvent*) {
    if (!Settings::values.bezel_enabled.GetValue() || screen_rects.empty()) {
        return;
    }
    QPainter painter(this);
    painter.setCompositionMode(QPainter::CompositionMode_Source);
    painter.fillRect(rect(), Qt::transparent);
    painter.setCompositionMode(QPainter::CompositionMode_SourceOver);
    PaintBezel(painter, width(), height(), screen_rects, Settings::values.bezel_style.GetValue(),
               DetectActiveSystem(virtual_boy), Settings::values.bezel_opacity.GetValue(),
               Settings::values.bezel_custom_path.GetValue());
}

} // namespace StormBezel
