// Copyright 2026 STORM 3DS Project
// Licensed under GPLv3 or any later version
#include "video_core/storm_librashader.h"
#include "common/file_util.h"
#include "common/logging/log.h"
#include "common/settings.h"
#include "core/frontend/framebuffer_layout.h"

#include <algorithm>
#include <array>
#include <atomic>
#include <cctype>
#include <chrono>
#include <cmath>
#include <deque>
#include <filesystem>
#include <fstream>
#include <iomanip>
#include <locale>
#include <mutex>
#include <sstream>
#include <string>
#include <unordered_map>
#include <unordered_set>
#include <vector>

#ifdef _WIN32
#include <windows.h>
#else
#include <dlfcn.h>
#endif
#ifdef __ANDROID__
#include <EGL/egl.h>
#endif

#if defined(ENABLE_VULKAN)
#define LIBRA_RUNTIME_VULKAN 1
#endif
#define LIBRA_RUNTIME_OPENGL 1
#include "librashader.h"

namespace VideoCore {

namespace {

std::atomic<u64> g_reload_generation{0};
std::atomic<bool> g_clear_history_requested{false};

struct DiagnosticsStore {
    static constexpr std::size_t MAX_ENTRIES = 64;
    std::mutex mutex;
    std::deque<std::string> queue;
    std::string last_signature;
    std::string last_summary;

    void Record(const std::string& backend, bool succeeded, const std::string& preset_path,
                u32 src_w, u32 src_h, u32 dst_w, u32 dst_h, const std::string& reason) {
        std::string sanitized_reason = reason;
        std::replace(sanitized_reason.begin(), sanitized_reason.end(), '\t', ' ');
        std::replace(sanitized_reason.begin(), sanitized_reason.end(), '\r', ' ');
        std::replace(sanitized_reason.begin(), sanitized_reason.end(), '\n', ' ');

        const std::string signature =
            backend + "|" + (succeeded ? "1" : "0") + "|" + preset_path + "|" + sanitized_reason;

        std::scoped_lock lock{mutex};
        last_summary = backend + ": " + (succeeded ? "OK" : ("FAIL - " + sanitized_reason));
        if (signature == last_signature) {
            return;
        }
        last_signature = signature;

        std::ostringstream oss;
        oss.imbue(std::locale::classic());
        oss << backend << '\t' << (succeeded ? "OK" : "FAIL") << '\t' << preset_path << '\t'
            << src_w << 'x' << src_h << '\t' << dst_w << 'x' << dst_h;
        if (!sanitized_reason.empty()) {
            oss << '\t' << sanitized_reason;
        }
        if (queue.size() >= MAX_ENTRIES) {
            queue.pop_front();
        }
        queue.push_back(oss.str());
    }

    std::vector<std::string> Consume() {
        std::scoped_lock lock{mutex};
        std::vector<std::string> out(queue.begin(), queue.end());
        queue.clear();
        return out;
    }

    std::string LastSummary() {
        std::scoped_lock lock{mutex};
        return last_summary;
    }
};

DiagnosticsStore& GetDiagnostics() {
    static DiagnosticsStore store;
    return store;
}

struct LibraApi {
    std::mutex init_mutex;
    void* handle = nullptr;
    bool attempted = false;

    PFN_libra_error_free error_free = nullptr;
    PFN_libra_error_write error_write = nullptr;
    PFN_libra_error_free_string error_free_string = nullptr;
    PFN_libra_preset_ctx_create preset_ctx_create = nullptr;
    PFN_libra_preset_ctx_free preset_ctx_free = nullptr;
    PFN_libra_preset_ctx_set_runtime preset_ctx_set_runtime = nullptr;
    PFN_libra_preset_ctx_set_core_name preset_ctx_set_core_name = nullptr;
    PFN_libra_preset_ctx_set_core_aspect_orientation preset_ctx_set_core_aspect_orientation = nullptr;
    PFN_libra_preset_ctx_set_view_aspect_orientation preset_ctx_set_view_aspect_orientation = nullptr;
    PFN_libra_preset_ctx_set_allow_rotation preset_ctx_set_allow_rotation = nullptr;
    PFN_libra_preset_create_with_options preset_create_with_options = nullptr;
    PFN_libra_preset_free preset_free = nullptr;
    PFN_libra_preset_get_runtime_params preset_get_runtime_params = nullptr;
    PFN_libra_preset_free_runtime_params preset_free_runtime_params = nullptr;

    PFN_libra_gl_filter_chain_create gl_chain_create = nullptr;
    PFN_libra_gl_filter_chain_frame gl_chain_frame = nullptr;
    PFN_libra_gl_filter_chain_set_param gl_chain_set_param = nullptr;
    PFN_libra_gl_filter_chain_free gl_chain_free = nullptr;

#ifdef ENABLE_VULKAN
    PFN_libra_vk_filter_chain_create vk_chain_create = nullptr;
    PFN_libra_vk_filter_chain_frame vk_chain_frame = nullptr;
    PFN_libra_vk_filter_chain_set_param vk_chain_set_param = nullptr;
    PFN_libra_vk_filter_chain_free vk_chain_free = nullptr;
#endif

    bool EnsureLoaded() {
        std::scoped_lock lock{init_mutex};
        if (handle != nullptr) {
            return preset_ctx_create && preset_create_with_options && preset_free;
        }
        if (attempted) {
            return false;
        }
        attempted = true;
#ifdef _WIN32
        HMODULE mod = LoadLibraryA("librashader.dll");
        if (!mod) {
            wchar_t exe_path[MAX_PATH]{};
            if (GetModuleFileNameW(nullptr, exe_path, MAX_PATH) > 0) {
                std::wstring dir(exe_path);
                const auto slash = dir.find_last_of(L"\\/");
                if (slash != std::wstring::npos) {
                    dir.resize(slash + 1);
                    dir += L"librashader.dll";
                    mod = LoadLibraryW(dir.c_str());
                }
            }
        }
        handle = static_cast<void*>(mod);
        if (!handle) {
            LOG_WARNING(Render, "librashader.dll not loaded (optional): error {}", GetLastError());
            return false;
        }
        auto load = [&](const char* sym) -> void* {
            return reinterpret_cast<void*>(GetProcAddress(static_cast<HMODULE>(handle), sym));
        };
#else
        handle = dlopen("liblibrashader.so", RTLD_NOW | RTLD_LOCAL);
        if (!handle) {
            LOG_WARNING(Render, "librashader not loaded (optional): {}", dlerror());
            return false;
        }
        auto load = [&](const char* sym) -> void* { return dlsym(handle, sym); };
#endif
        error_free = reinterpret_cast<PFN_libra_error_free>(load("libra_error_free"));
        error_write = reinterpret_cast<PFN_libra_error_write>(load("libra_error_write"));
        error_free_string =
            reinterpret_cast<PFN_libra_error_free_string>(load("libra_error_free_string"));
        preset_ctx_create =
            reinterpret_cast<PFN_libra_preset_ctx_create>(load("libra_preset_ctx_create"));
        preset_ctx_free = reinterpret_cast<PFN_libra_preset_ctx_free>(load("libra_preset_ctx_free"));
        preset_ctx_set_runtime =
            reinterpret_cast<PFN_libra_preset_ctx_set_runtime>(load("libra_preset_ctx_set_runtime"));
        preset_ctx_set_core_name = reinterpret_cast<PFN_libra_preset_ctx_set_core_name>(
            load("libra_preset_ctx_set_core_name"));
        preset_ctx_set_core_aspect_orientation =
            reinterpret_cast<PFN_libra_preset_ctx_set_core_aspect_orientation>(
                load("libra_preset_ctx_set_core_aspect_orientation"));
        preset_ctx_set_view_aspect_orientation =
            reinterpret_cast<PFN_libra_preset_ctx_set_view_aspect_orientation>(
                load("libra_preset_ctx_set_view_aspect_orientation"));
        preset_ctx_set_allow_rotation = reinterpret_cast<PFN_libra_preset_ctx_set_allow_rotation>(
            load("libra_preset_ctx_set_allow_rotation"));
        preset_create_with_options = reinterpret_cast<PFN_libra_preset_create_with_options>(
            load("libra_preset_create_with_options"));
        preset_free = reinterpret_cast<PFN_libra_preset_free>(load("libra_preset_free"));
        preset_get_runtime_params = reinterpret_cast<PFN_libra_preset_get_runtime_params>(
            load("libra_preset_get_runtime_params"));
        preset_free_runtime_params = reinterpret_cast<PFN_libra_preset_free_runtime_params>(
            load("libra_preset_free_runtime_params"));

        gl_chain_create =
            reinterpret_cast<PFN_libra_gl_filter_chain_create>(load("libra_gl_filter_chain_create"));
        gl_chain_frame =
            reinterpret_cast<PFN_libra_gl_filter_chain_frame>(load("libra_gl_filter_chain_frame"));
        gl_chain_set_param = reinterpret_cast<PFN_libra_gl_filter_chain_set_param>(
            load("libra_gl_filter_chain_set_param"));
        gl_chain_free =
            reinterpret_cast<PFN_libra_gl_filter_chain_free>(load("libra_gl_filter_chain_free"));
#ifdef ENABLE_VULKAN
        vk_chain_create =
            reinterpret_cast<PFN_libra_vk_filter_chain_create>(load("libra_vk_filter_chain_create"));
        vk_chain_frame =
            reinterpret_cast<PFN_libra_vk_filter_chain_frame>(load("libra_vk_filter_chain_frame"));
        vk_chain_set_param = reinterpret_cast<PFN_libra_vk_filter_chain_set_param>(
            load("libra_vk_filter_chain_set_param"));
        vk_chain_free =
            reinterpret_cast<PFN_libra_vk_filter_chain_free>(load("libra_vk_filter_chain_free"));
#endif
        return preset_ctx_create && preset_create_with_options && preset_free;
    }

    std::string DescribeAndFreeErr(const char* ctx, libra_error_t err) {
        std::string description;
        if (!err) {
            return description;
        }
        char* msg = nullptr;
        if (error_write && error_write(err, &msg) == 0 && msg) {
            description = msg;
            LOG_ERROR(Render, "librashader {} failed: {}", ctx, msg);
            if (error_free_string) {
                error_free_string(&msg);
            }
        } else {
            LOG_ERROR(Render, "librashader {} failed", ctx);
        }
        if (error_free) {
            error_free(&err);
        }
        if (description.empty()) {
            description = std::string(ctx) + " failed";
        }
        return description;
    }

    void LogErr(const char* ctx, libra_error_t err) {
        (void)DescribeAndFreeErr(ctx, err);
    }
};

LibraApi& GetLibra() {
    static LibraApi api;
    return api;
}

struct PresetCleanupGuard {
    LibraApi& api;
    libra_preset_ctx_t& ctx;
    libra_shader_preset_t& preset;

    ~PresetCleanupGuard() {
        if (preset != nullptr && api.preset_free) {
            (void)api.preset_free(&preset);
        }
        if (ctx != nullptr && api.preset_ctx_free) {
            (void)api.preset_ctx_free(&ctx);
        }
    }
};

std::string TrimWhitespace(std::string s) {
    const auto is_space = [](unsigned char c) {
        return c == ' ' || c == '\t' || c == '\r' || c == '\n';
    };
    while (!s.empty() && is_space(static_cast<unsigned char>(s.front()))) {
        s.erase(s.begin());
    }
    while (!s.empty() && is_space(static_cast<unsigned char>(s.back()))) {
        s.pop_back();
    }
    return s;
}

void ExtractPresetDefaults(LibraApi& api, const libra_shader_preset_t& preset,
                           std::unordered_map<std::string, float>& out_defaults) {
    out_defaults.clear();
    if (!api.preset_get_runtime_params || !api.preset_free_runtime_params) {
        return;
    }
    libra_preset_param_list_t list{};
    if (libra_error_t err = api.preset_get_runtime_params(&preset, &list)) {
        api.LogErr("preset_get_runtime_params", err);
        return;
    }
    if (list.parameters && list.length > 0) {
        for (uint64_t i = 0; i < list.length; ++i) {
            const auto& p = list.parameters[i];
            if (p.name && p.name[0] != '\0') {
                out_defaults[p.name] = p.initial;
            }
        }
    }
    if (libra_error_t err = api.preset_free_runtime_params(list)) {
        api.LogErr("preset_free_runtime_params", err);
    }
}

void ConfigurePresetContext(LibraApi& api, libra_preset_ctx_t* ctx, LIBRA_PRESET_CTX_RUNTIME runtime,
                            u32 output_width, u32 output_height) {
    if (api.preset_ctx_set_runtime) {
        api.preset_ctx_set_runtime(ctx, runtime);
    }
    if (api.preset_ctx_set_core_name) {
        api.preset_ctx_set_core_name(ctx, "STORM 3DS");
    }
    const auto orient = (output_height > output_width) ? LIBRA_PRESET_CTX_ORIENTATION_VERTICAL
                                                       : LIBRA_PRESET_CTX_ORIENTATION_HORIZONTAL;
    if (api.preset_ctx_set_core_aspect_orientation) {
        api.preset_ctx_set_core_aspect_orientation(ctx, orient);
    }
    if (api.preset_ctx_set_view_aspect_orientation) {
        api.preset_ctx_set_view_aspect_orientation(ctx, orient);
    }
    if (api.preset_ctx_set_allow_rotation) {
        api.preset_ctx_set_allow_rotation(ctx, false);
    }
}

#ifdef __ANDROID__
const void* AndroidGlProcLoader(const char* name) {
    static void* gles_v3 = dlopen("libGLESv3.so", RTLD_NOW | RTLD_LOCAL);
    static void* gles_v2 = dlopen("libGLESv2.so", RTLD_NOW | RTLD_LOCAL);

    if (!name) {
        return nullptr;
    }
    if (gles_v3) {
        if (void* sym = dlsym(gles_v3, name)) {
            return sym;
        }
    }
    if (gles_v2) {
        if (void* sym = dlsym(gles_v2, name)) {
            return sym;
        }
    }
    if (void* sym = dlsym(RTLD_DEFAULT, name)) {
        return sym;
    }
    return reinterpret_cast<const void*>(eglGetProcAddress(name));
}
#elif defined(_WIN32)
const void* WinGlProcLoader(const char* name) {
    if (!name) {
        return nullptr;
    }
    void* proc = nullptr;
    HMODULE gl_mod = GetModuleHandleA("opengl32.dll");
    if (!gl_mod) {
        gl_mod = LoadLibraryA("opengl32.dll");
    }
    if (gl_mod) {
        using PFN_wglGetProcAddress = PROC(WINAPI*)(LPCSTR);
        auto wgl_get_proc =
            reinterpret_cast<PFN_wglGetProcAddress>(GetProcAddress(gl_mod, "wglGetProcAddress"));
        if (wgl_get_proc) {
            proc = reinterpret_cast<void*>(wgl_get_proc(name));
        }
        if (proc == nullptr || proc == reinterpret_cast<void*>(0x1) ||
            proc == reinterpret_cast<void*>(0x2) || proc == reinterpret_cast<void*>(0x3) ||
            proc == reinterpret_cast<void*>(-1)) {
            proc = reinterpret_cast<void*>(GetProcAddress(gl_mod, name));
        }
    }
    return proc;
}
#endif

struct GlStateGuard {
    GLint draw_fbo = 0;
    GLint read_fbo = 0;
    GLint program = 0;
    GLint vao = 0;
    GLint active_texture = GL_TEXTURE0;
    GLint tex2d_active = 0;
    GLint tex2d_unit0 = 0;
    GLint viewport[4]{};
    GLint scissor_box[4]{};
    GLboolean scissor_test = GL_FALSE;
    GLboolean blend = GL_FALSE;
    GLboolean depth_test = GL_FALSE;
    GLboolean cull_face = GL_FALSE;
    GLboolean stencil_test = GL_FALSE;
    GLboolean color_mask[4]{GL_TRUE, GL_TRUE, GL_TRUE, GL_TRUE};
    GLint pack_align = 4;
    GLint unpack_align = 4;

    GlStateGuard() {
        glGetIntegerv(GL_DRAW_FRAMEBUFFER_BINDING, &draw_fbo);
        glGetIntegerv(GL_READ_FRAMEBUFFER_BINDING, &read_fbo);
        glGetIntegerv(GL_CURRENT_PROGRAM, &program);
        glGetIntegerv(GL_VERTEX_ARRAY_BINDING, &vao);
        glGetIntegerv(GL_ACTIVE_TEXTURE, &active_texture);
        glGetIntegerv(GL_TEXTURE_BINDING_2D, &tex2d_active);
        glActiveTexture(GL_TEXTURE0);
        glGetIntegerv(GL_TEXTURE_BINDING_2D, &tex2d_unit0);
        glActiveTexture(active_texture);
        glGetIntegerv(GL_VIEWPORT, viewport);
        glGetIntegerv(GL_SCISSOR_BOX, scissor_box);
        scissor_test = glIsEnabled(GL_SCISSOR_TEST);
        blend = glIsEnabled(GL_BLEND);
        depth_test = glIsEnabled(GL_DEPTH_TEST);
        cull_face = glIsEnabled(GL_CULL_FACE);
        stencil_test = glIsEnabled(GL_STENCIL_TEST);
        glGetBooleanv(GL_COLOR_WRITEMASK, color_mask);
        glGetIntegerv(GL_PACK_ALIGNMENT, &pack_align);
        glGetIntegerv(GL_UNPACK_ALIGNMENT, &unpack_align);
    }

    ~GlStateGuard() {
        auto set_cap = [](GLenum cap, GLboolean enabled) {
            if (enabled) {
                glEnable(cap);
            } else {
                glDisable(cap);
            }
        };
        glUseProgram(program);
        glBindVertexArray(vao);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, tex2d_unit0);
        if (active_texture != GL_TEXTURE0) {
            glActiveTexture(active_texture);
            glBindTexture(GL_TEXTURE_2D, tex2d_active);
        }
        glBindFramebuffer(GL_READ_FRAMEBUFFER, read_fbo);
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, draw_fbo);
        glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        glScissor(scissor_box[0], scissor_box[1], scissor_box[2], scissor_box[3]);
        set_cap(GL_SCISSOR_TEST, scissor_test);
        set_cap(GL_BLEND, blend);
        set_cap(GL_DEPTH_TEST, depth_test);
        set_cap(GL_CULL_FACE, cull_face);
        set_cap(GL_STENCIL_TEST, stencil_test);
        glColorMask(color_mask[0], color_mask[1], color_mask[2], color_mask[3]);
        glPixelStorei(GL_PACK_ALIGNMENT, pack_align);
        glPixelStorei(GL_UNPACK_ALIGNMENT, unpack_align);
    }
};

} // namespace

struct StormLibrashader::Impl {
    std::mutex mutex;
    std::string active_preset;
    std::string failed_preset;
    int active_filter_mode = -1;
    std::string applied_params_raw;
    std::unordered_map<std::string, float> default_params;
    std::unordered_map<std::string, float> applied_params;
    u64 last_reload_generation = 0;
    u64 frame_count = 0;
    std::chrono::steady_clock::time_point last_frame_time{};
    bool has_last_frame_time = false;
    u32 last_src_w = 0;
    u32 last_src_h = 0;
    u32 last_dst_w = 0;
    u32 last_dst_h = 0;

#ifdef ENABLE_VULKAN
    libra_vk_filter_chain_t vk_chain = nullptr;
    vk::Device vk_device{};
#endif

    libra_gl_filter_chain_t gl_chain = nullptr;
    GLuint gl_out_tex = 0;
    GLuint gl_out_fbo = 0;
    u32 gl_out_w = 0;
    u32 gl_out_h = 0;

    u32 ComputeFrametimeDeltaMs() {
        const auto now = std::chrono::steady_clock::now();
        u32 delta = 16;
        if (has_last_frame_time) {
            const auto ms =
                std::chrono::duration_cast<std::chrono::milliseconds>(now - last_frame_time).count();
            delta = static_cast<u32>(std::clamp<s64>(ms, 1, 100));
        }
        last_frame_time = now;
        has_last_frame_time = true;
        return delta;
    }

    template <typename SetParamFn>
    void SyncParameterOverrides(const std::string& raw_params, SetParamFn&& set_param_fn) {
        if (raw_params == applied_params_raw) {
            return;
        }
        const auto parsed = ParseParameterOverrides(raw_params);
        std::unordered_map<std::string, float> next_map;
        next_map.reserve(parsed.size());
        for (const auto& [name, val] : parsed) {
            next_map[name] = val;
        }

        // Restore any previously overridden parameters that were removed back to preset defaults.
        for (const auto& [prev_name, _] : applied_params) {
            if (next_map.find(prev_name) == next_map.end()) {
                if (const auto def_it = default_params.find(prev_name);
                    def_it != default_params.end()) {
                    set_param_fn(prev_name.c_str(), def_it->second);
                }
            }
        }

        for (const auto& [name, val] : parsed) {
            set_param_fn(name.c_str(), val);
        }

        applied_params_raw = raw_params;
        applied_params = std::move(next_map);
    }
};

StormLibrashader::StormLibrashader() : impl(std::make_unique<Impl>()) {}

StormLibrashader::~StormLibrashader() {
#ifdef ENABLE_VULKAN
    ResetVulkan();
#endif
    ResetOpenGL();
}

bool StormLibrashader::IsLibraryAvailable() {
    return GetLibra().EnsureLoaded();
}

void StormLibrashader::RequestClearHistory() {
    g_clear_history_requested.store(true, std::memory_order_release);
}

void StormLibrashader::RequestReload() {
    g_reload_generation.fetch_add(1, std::memory_order_acq_rel);
}

std::string StormLibrashader::GetLastDiagnosticSummary() {
    return GetDiagnostics().LastSummary();
}

std::vector<std::string> StormLibrashader::ConsumeDiagnostics() {
    return GetDiagnostics().Consume();
}

std::vector<std::pair<std::string, float>> StormLibrashader::ParseParameterOverrides(
    const std::string& raw) {
    std::vector<std::pair<std::string, float>> out;
    if (raw.empty()) {
        return out;
    }

    std::size_t start = 0;
    while (start <= raw.size()) {
        const auto end = raw.find_first_of("\n\r;,", start);
        const std::string token = TrimWhitespace(
            end == std::string::npos ? raw.substr(start) : raw.substr(start, end - start));
        if (!token.empty()) {
            const auto eq = token.find('=');
            if (eq != std::string::npos) {
                std::string key = TrimWhitespace(token.substr(0, eq));
                std::string val_str = TrimWhitespace(token.substr(eq + 1));
                if (!key.empty() && !val_str.empty()) {
                    std::istringstream iss(val_str);
                    iss.imbue(std::locale::classic());
                    float val = 0.0f;
                    if ((iss >> val) && std::isfinite(val)) {
                        out.emplace_back(std::move(key), val);
                    }
                }
            }
        }
        if (end == std::string::npos) {
            break;
        }
        start = end + 1;
    }
    return out;
}

namespace {

std::string ToLowerStr(std::string s) {
    std::transform(s.begin(), s.end(), s.begin(), [](unsigned char c) {
        return static_cast<char>(std::tolower(c));
    });
    return s;
}

std::string UnquoteValue(std::string s) {
    s = TrimWhitespace(s);
    if (s.size() >= 2 &&
        ((s.front() == '"' && s.back() == '"') || (s.front() == '\'' && s.back() == '\''))) {
        return s.substr(1, s.size() - 2);
    }
    return s;
}

u64 Fnv1a64(const std::string& data) {
    u64 h = 14695981039346656037ULL;
    for (unsigned char c : data) {
        h ^= static_cast<u64>(c);
        h *= 1099511628211ULL;
    }
    return h;
}

std::string Hex64(u64 val) {
    std::ostringstream oss;
    oss << std::hex << std::setw(16) << std::setfill('0') << val;
    return oss.str();
}

std::filesystem::path GetShaderTranspileCacheRoot() {
    std::error_code ec;
    std::string cache_dir = FileUtil::GetUserPath(FileUtil::UserPath::CacheDir);
    std::filesystem::path root;
    if (!cache_dir.empty()) {
        root = std::filesystem::path(cache_dir) / "storm_retroarch_cache";
    } else {
        root = std::filesystem::temp_directory_path(ec) / "storm_retroarch_cache";
    }
    std::filesystem::create_directories(root, ec);
    return root;
}

bool ReadTextFileUtf8(const std::filesystem::path& path, std::string& out) {
    std::ifstream ifs(path, std::ios::binary);
    if (!ifs.is_open()) {
        return false;
    }
    std::ostringstream ss;
    ss << ifs.rdbuf();
    out = ss.str();
    if (out.size() >= 3 && static_cast<unsigned char>(out[0]) == 0xEF &&
        static_cast<unsigned char>(out[1]) == 0xBB && static_cast<unsigned char>(out[2]) == 0xBF) {
        out.erase(0, 3);
    }
    return true;
}

bool WriteTextFileUtf8(const std::filesystem::path& path, const std::string& text) {
    std::error_code ec;
    std::filesystem::create_directories(path.parent_path(), ec);
    std::ofstream ofs(path, std::ios::binary | std::ios::trunc);
    if (!ofs.is_open()) {
        return false;
    }
    ofs.write(text.data(), static_cast<std::streamsize>(text.size()));
    return ofs.good();
}

std::string NormalizeForwardSlashes(const std::filesystem::path& p) {
    std::string s = p.generic_string();
    return s;
}

std::string ExpandIncludesRecursive(const std::filesystem::path& file_path, int depth,
                                    std::unordered_set<std::string>& visited) {
    if (depth > 12) {
        return {};
    }
    std::string content;
    if (!ReadTextFileUtf8(file_path, content)) {
        return {};
    }
    const std::string key = NormalizeForwardSlashes(file_path);
    visited.insert(key);

    std::ostringstream out;
    std::istringstream iss(content);
    std::string line;
    while (std::getline(iss, line)) {
        if (!line.empty() && line.back() == '\r') {
            line.pop_back();
        }
        const std::string trimmed = TrimWhitespace(line);
        if (trimmed.rfind("#include", 0) == 0) {
            const auto q1 = trimmed.find('"');
            const auto q2 = (q1 != std::string::npos) ? trimmed.find('"', q1 + 1) : std::string::npos;
            if (q1 != std::string::npos && q2 != std::string::npos && q2 > q1 + 1) {
                const std::string inc_rel = trimmed.substr(q1 + 1, q2 - q1 - 1);
                const std::filesystem::path inc_path = (file_path.parent_path() / inc_rel).lexically_normal();
                const std::string inc_key = NormalizeForwardSlashes(inc_path);
                if (visited.find(inc_key) == visited.end() && std::filesystem::exists(inc_path)) {
                    out << ExpandIncludesRecursive(inc_path, depth + 1, visited) << "\n";
                    continue;
                }
            }
        }
        out << line << "\n";
    }
    return out.str();
}

bool TryEvalKnownPreprocExpr(const std::string& raw_expr, bool is_vertex, bool& result) {
    std::string expr = TrimWhitespace(raw_expr);
    // Strip trailing // comments
    if (const auto cpos = expr.find("//"); cpos != std::string::npos) {
        expr = TrimWhitespace(expr.substr(0, cpos));
    }
    // Strip enclosing parentheses
    while (expr.size() >= 2 && expr.front() == '(' && expr.back() == ')') {
        int depth = 0;
        bool wraps_all = true;
        for (std::size_t i = 0; i + 1 < expr.size(); ++i) {
            if (expr[i] == '(') ++depth;
            else if (expr[i] == ')') --depth;
            if (depth == 0) {
                wraps_all = false;
                break;
            }
        }
        if (!wraps_all) break;
        expr = TrimWhitespace(expr.substr(1, expr.size() - 2));
    }

    auto check_ident = [&](const std::string& id, bool& val) -> bool {
        if (id == "VERTEX") { val = is_vertex; return true; }
        if (id == "FRAGMENT") { val = !is_vertex; return true; }
        if (id == "PARAMETER_UNIFORM") { val = true; return true; }
        if (id == "GL_ES") { val = false; return true; }
        if (id == "GL_FRAGMENT_PRECISION_HIGH") { val = true; return true; }
        return false;
    };

    if (expr.rfind("defined", 0) == 0) {
        std::string rest = TrimWhitespace(expr.substr(7));
        if (rest.size() >= 2 && rest.front() == '(' && rest.back() == ')') {
            rest = TrimWhitespace(rest.substr(1, rest.size() - 2));
        }
        return check_ident(rest, result);
    }
    if (!expr.empty() && expr[0] == '!') {
        bool inner = false;
        if (TryEvalKnownPreprocExpr(expr.substr(1), is_vertex, inner)) {
            result = !inner;
            return true;
        }
        return false;
    }
    if (expr.find("__VERSION__") != std::string::npos) {
        auto parse_rhs = [&](const std::string& op, int& rhs) -> bool {
            const auto pos = expr.find(op);
            if (pos == std::string::npos) return false;
            const std::string num = TrimWhitespace(expr.substr(pos + op.size()));
            try {
                rhs = std::stoi(num);
                return true;
            } catch (...) {
                return false;
            }
        };
        int rhs = 0;
        if (parse_rhs(">=", rhs)) { result = (450 >= rhs); return true; }
        if (parse_rhs("<=", rhs)) { result = (450 <= rhs); return true; }
        if (parse_rhs("==", rhs)) { result = (450 == rhs); return true; }
        if (parse_rhs("!=", rhs)) { result = (450 != rhs); return true; }
        if (parse_rhs(">", rhs)) { result = (450 > rhs); return true; }
        if (parse_rhs("<", rhs)) { result = (450 < rhs); return true; }
    }
    return check_ident(expr, result);
}

std::string FilterStagePreproc(const std::string& src, bool is_vertex) {
    struct Frame {
        bool known = false;
        bool parent_active = true;
        bool active = true;
        bool any_taken = false;
    };
    std::vector<Frame> stack;
    auto is_active = [&]() -> bool {
        return stack.empty() ? true : stack.back().active;
    };

    std::ostringstream out;
    std::istringstream iss(src);
    std::string line;
    while (std::getline(iss, line)) {
        if (!line.empty() && line.back() == '\r') {
            line.pop_back();
        }
        const std::string trimmed = TrimWhitespace(line);
        if (trimmed.rfind("#ifdef ", 0) == 0 || trimmed.rfind("#ifdef\t", 0) == 0) {
            const std::string id = TrimWhitespace(trimmed.substr(6));
            bool val = false;
            const bool parent = is_active();
            if (TryEvalKnownPreprocExpr("defined(" + id + ")", is_vertex, val)) {
                stack.push_back(Frame{true, parent, parent && val, val});
                continue;
            }
            stack.push_back(Frame{false, parent, parent, true});
            if (parent) out << line << "\n";
            continue;
        }
        if (trimmed.rfind("#ifndef ", 0) == 0 || trimmed.rfind("#ifndef\t", 0) == 0) {
            const std::string id = TrimWhitespace(trimmed.substr(7));
            bool val = false;
            const bool parent = is_active();
            if (TryEvalKnownPreprocExpr("defined(" + id + ")", is_vertex, val)) {
                const bool taken = !val;
                stack.push_back(Frame{true, parent, parent && taken, taken});
                continue;
            }
            stack.push_back(Frame{false, parent, parent, true});
            if (parent) out << line << "\n";
            continue;
        }
        if (trimmed.rfind("#if ", 0) == 0 || trimmed.rfind("#if\t", 0) == 0 ||
            trimmed.rfind("#if(", 0) == 0) {
            const std::string expr = TrimWhitespace(trimmed.substr(3));
            bool val = false;
            const bool parent = is_active();
            if (TryEvalKnownPreprocExpr(expr, is_vertex, val)) {
                stack.push_back(Frame{true, parent, parent && val, val});
                continue;
            }
            stack.push_back(Frame{false, parent, parent, true});
            if (parent) out << line << "\n";
            continue;
        }
        if (trimmed.rfind("#elif ", 0) == 0 || trimmed.rfind("#elif\t", 0) == 0 ||
            trimmed.rfind("#elif(", 0) == 0) {
            if (!stack.empty()) {
                auto& f = stack.back();
                if (f.known) {
                    const std::string expr = TrimWhitespace(trimmed.substr(5));
                    bool val = false;
                    if (!f.any_taken && TryEvalKnownPreprocExpr(expr, is_vertex, val)) {
                        f.active = f.parent_active && val;
                        f.any_taken = val;
                    } else {
                        f.active = false;
                    }
                    continue;
                }
                if (f.parent_active) out << line << "\n";
                continue;
            }
        }
        if (trimmed == "#else" || trimmed.rfind("#else ", 0) == 0 ||
            trimmed.rfind("#else/", 0) == 0) {
            if (!stack.empty()) {
                auto& f = stack.back();
                if (f.known) {
                    f.active = f.parent_active && !f.any_taken;
                    f.any_taken = true;
                    continue;
                }
                if (f.parent_active) out << line << "\n";
                continue;
            }
        }
        if (trimmed == "#endif" || trimmed.rfind("#endif ", 0) == 0 ||
            trimmed.rfind("#endif/", 0) == 0) {
            if (!stack.empty()) {
                const bool was_known = stack.back().known;
                const bool parent = stack.back().parent_active;
                stack.pop_back();
                if (!was_known && parent) out << line << "\n";
                continue;
            }
        }
        if (is_active()) {
            out << line << "\n";
        }
    }
    return out.str();
}

std::vector<std::string> SplitTokens(const std::string& line) {
    std::vector<std::string> toks;
    std::string cur;
    for (char c : line) {
        if (std::isspace(static_cast<unsigned char>(c)) || c == ';' || c == ',') {
            if (!cur.empty()) {
                toks.push_back(cur);
                cur.clear();
            }
            if (c == ';') toks.push_back(";");
            else if (c == ',') toks.push_back(",");
        } else {
            cur.push_back(c);
        }
    }
    if (!cur.empty()) toks.push_back(cur);
    return toks;
}

bool IsGlslTypeName(const std::string& t) {
    static const std::unordered_set<std::string> kTypes{
        "float", "vec2", "vec3", "vec4", "int", "ivec2", "ivec3", "ivec4",
        "uint", "uvec2", "uvec3", "uvec4", "bool", "bvec2", "bvec3", "bvec4",
        "mat2", "mat3", "mat4", "sampler2D",
    };
    return kTypes.find(t) != kTypes.end();
}

bool IsPrecisionQual(const std::string& t) {
    return t == "COMPAT_PRECISION" || t == "lowp" || t == "mediump" || t == "highp";
}

bool IsInterpQual(const std::string& t) {
    return t == "flat" || t == "noperspective" || t == "smooth" || t == "centroid";
}

struct GlslVarying {
    std::string name;
    std::string type;
    std::string interp;
    std::string array_suffix;
    int location = 0;
    int slots = 1;
};

int EstimateSlots(const std::string& type, const std::string& array_suffix) {
    int base = 1;
    if (type == "mat2") base = 2;
    else if (type == "mat3") base = 3;
    else if (type == "mat4") base = 4;
    if (!array_suffix.empty() && array_suffix.front() == '[' && array_suffix.back() == ']') {
        try {
            const int n = std::stoi(array_suffix.substr(1, array_suffix.size() - 2));
            if (n > 1 && n <= 16) return base * n;
        } catch (...) {}
    }
    return base;
}

bool TranspileRetroArchGlslToSlang(const std::filesystem::path& glsl_path,
                                   const std::filesystem::path& out_slang_path,
                                   std::string* error_out) {
    std::unordered_set<std::string> visited;
    const std::string raw = ExpandIncludesRecursive(glsl_path, 0, visited);
    if (raw.empty()) {
        if (error_out) *error_out = "Failed to read GLSL shader: " + glsl_path.string();
        return false;
    }

    // Already a Slang shader (#version 450 + #pragma stage)? Copy directly.
    if (raw.find("#pragma stage") != std::string::npos) {
        return WriteTextFileUtf8(out_slang_path, raw);
    }

    // Collect #pragma parameter lines & parameter names
    std::vector<std::string> pragma_lines;
    std::vector<std::string> param_names;
    std::unordered_set<std::string> param_set;
    {
        std::istringstream iss(raw);
        std::string line;
        while (std::getline(iss, line)) {
            if (!line.empty() && line.back() == '\r') line.pop_back();
            const std::string trimmed = TrimWhitespace(line);
            if (trimmed.rfind("#pragma parameter ", 0) == 0 ||
                trimmed.rfind("#pragma parameter\t", 0) == 0) {
                pragma_lines.push_back(trimmed);
                const auto toks = SplitTokens(trimmed);
                if (toks.size() >= 3 && param_set.insert(toks[2]).second) {
                    param_names.push_back(toks[2]);
                }
            }
        }
    }

    const bool has_stage_guards = (raw.find("VERTEX") != std::string::npos &&
                                   raw.find("FRAGMENT") != std::string::npos);
    const std::string v_raw = has_stage_guards ? FilterStagePreproc(raw, true) : std::string();
    const std::string f_raw = has_stage_guards ? FilterStagePreproc(raw, false) : raw;

    std::vector<GlslVarying> varyings;
    std::unordered_map<std::string, std::size_t> varying_index;
    int next_varying_loc = 0;

    auto register_varying = [&](const std::string& name, const std::string& type,
                                const std::string& interp, const std::string& arr) {
        if (varying_index.find(name) != varying_index.end()) {
            return;
        }
        GlslVarying v;
        v.name = name;
        v.type = type;
        v.interp = interp;
        v.array_suffix = arr;
        v.location = next_varying_loc;
        v.slots = EstimateSlots(type, arr);
        next_varying_loc += v.slots;
        varying_index[name] = varyings.size();
        varyings.push_back(std::move(v));
    };

    bool frame_count_is_float = false;
    bool uses_orig_texture = false;
    std::vector<std::string> extra_samplers;
    std::unordered_set<std::string> extra_sampler_set;
    std::vector<std::string> vertex_varying_names;
    std::vector<std::string> fragment_varying_names;
    std::unordered_set<std::string> vertex_varying_set;
    std::unordered_set<std::string> fragment_varying_set;

    auto process_stage = [&](const std::string& stage_src, bool is_vertex) -> std::string {
        std::ostringstream body;
        std::istringstream iss(stage_src);
        std::string line;
        int brace_depth = 0;
        while (std::getline(iss, line)) {
            if (!line.empty() && line.back() == '\r') line.pop_back();
            const std::string trimmed = TrimWhitespace(line);

            // Track brace depth conservatively (ignoring // comments)
            std::string code_part = trimmed;
            if (const auto cpos = code_part.find("//"); cpos != std::string::npos) {
                code_part = TrimWhitespace(code_part.substr(0, cpos));
            }
            const bool at_top = (brace_depth == 0);
            for (char c : code_part) {
                if (c == '{') ++brace_depth;
                else if (c == '}') brace_depth = std::max(0, brace_depth - 1);
            }

            if (trimmed.empty()) {
                body << "\n";
                continue;
            }
            if (trimmed.rfind("#version", 0) == 0 || trimmed.rfind("#pragma parameter", 0) == 0 ||
                trimmed.rfind("precision ", 0) == 0) {
                continue;
            }
            if (trimmed.rfind("#define ", 0) == 0 || trimmed.rfind("#define\t", 0) == 0) {
                const auto toks = SplitTokens(trimmed);
                if (toks.size() >= 2) {
                    const std::string& macro = toks[1];
                    if (macro == "COMPAT_VARYING" || macro == "COMPAT_ATTRIBUTE" ||
                        macro == "COMPAT_TEXTURE" || macro == "COMPAT_PRECISION" ||
                        macro == "FragColor" || macro == "COMPAT_OUT") {
                        continue;
                    }
                    if (macro == "Source" && toks.size() >= 3 && toks[2] == "Texture") {
                        continue;
                    }
                }
                body << line << "\n";
                continue;
            }

            if (at_top && !code_part.empty() && code_part.back() == ';' &&
                code_part.find('(') == std::string::npos) {
                const auto toks = SplitTokens(code_part);
                std::size_t idx = 0;
                std::string interp;
                while (idx < toks.size() && IsInterpQual(toks[idx])) {
                    interp = toks[idx++];
                }
                if (idx < toks.size()) {
                    const std::string& storage = toks[idx];
                    // 1. Vertex attributes
                    if (is_vertex && (storage == "COMPAT_ATTRIBUTE" || storage == "attribute" ||
                                      storage == "in")) {
                        continue;
                    }
                    // 2. Fragment output
                    if (!is_vertex && storage == "out") {
                        // Strip `out vec4 FragColor;` (we emit layout(location = 0) out vec4 FragColor;)
                        bool is_frag_out = false;
                        for (const auto& t : toks) {
                            if (t == "FragColor" || t == "vFragColor") {
                                is_frag_out = true;
                                break;
                            }
                        }
                        if (is_frag_out) continue;
                    }
                    // 3. Varyings
                    if (storage == "COMPAT_VARYING" || storage == "varying" ||
                        (is_vertex && storage == "out") || (!is_vertex && storage == "in")) {
                        ++idx;
                        while (idx < toks.size() && IsPrecisionQual(toks[idx])) ++idx;
                        if (idx < toks.size() && IsGlslTypeName(toks[idx])) {
                            const std::string type = toks[idx++];
                            while (idx < toks.size() && toks[idx] != ";") {
                                if (toks[idx] == ",") { ++idx; continue; }
                                std::string raw_name = toks[idx++];
                                std::string arr;
                                if (const auto b = raw_name.find('['); b != std::string::npos) {
                                    arr = raw_name.substr(b);
                                    raw_name = raw_name.substr(0, b);
                                }
                                if (!raw_name.empty()) {
                                    register_varying(raw_name, type, interp, arr);
                                    if (is_vertex) {
                                        if (vertex_varying_set.insert(raw_name).second) {
                                            vertex_varying_names.push_back(raw_name);
                                        }
                                    } else {
                                        if (fragment_varying_set.insert(raw_name).second) {
                                            fragment_varying_names.push_back(raw_name);
                                        }
                                    }
                                }
                            }
                            continue;
                        }
                    }
                    // 4. Uniforms
                    if (storage == "uniform") {
                        ++idx;
                        while (idx < toks.size() && IsPrecisionQual(toks[idx])) ++idx;
                        if (idx + 1 < toks.size()) {
                            const std::string& type = toks[idx];
                            const std::string& uname = toks[idx + 1];
                            if (type == "sampler2D") {
                                if (uname == "Texture" || uname == "Source") {
                                    continue;
                                }
                                if (uname == "OrigTexture" || uname == "Original") {
                                    uses_orig_texture = true;
                                    continue;
                                }
                                if (extra_sampler_set.insert(uname).second) {
                                    extra_samplers.push_back(uname);
                                }
                                continue;
                            }
                            if (uname == "FrameCount") {
                                if (type == "float") frame_count_is_float = true;
                                continue;
                            }
                            static const std::unordered_set<std::string> kBuiltins{
                                "MVPMatrix", "OutputSize", "InputSize", "TextureSize",
                                "OrigInputSize", "OrigTextureSize", "FrameDirection",
                                "PassPrev1TextureSize", "PassPrev1InputSize",
                                "PassPrev2TextureSize", "PassPrev2InputSize",
                                "PassPrev3TextureSize", "PassPrev3InputSize",
                                "PassPrev4TextureSize", "PassPrev4InputSize",
                                "PrevTextureSize", "PrevInputSize",
                            };
                            if (kBuiltins.find(uname) != kBuiltins.end() ||
                                param_set.find(uname) != param_set.end()) {
                                continue;
                            }
                        }
                    }
                }
            }

            body << line << "\n";
        }
        return body.str();
    };

    const std::string v_body = has_stage_guards ? process_stage(v_raw, true) : std::string();
    const std::string f_body = process_stage(f_raw, false);

    // Emit valid #version 450 .slang file
    std::ostringstream slang;
    slang << "#version 450\n\n";
    for (const auto& p : pragma_lines) {
        slang << p << "\n";
    }
    if (!pragma_lines.empty()) {
        slang << "\n";
    }

    slang << "layout(std140, set = 0, binding = 0) uniform UBO {\n"
          << "    mat4 MVP;\n"
          << "    vec4 OutputSize;\n"
          << "    vec4 OriginalSize;\n"
          << "    vec4 SourceSize;\n"
          << "    uint FrameCount;\n"
          << "    int FrameDirection;\n";
    for (const auto& pn : param_names) {
        slang << "    float " << pn << ";\n";
    }
    slang << "} global;\n\n";

    slang << "#define COMPAT_PRECISION\n"
          << "#define COMPAT_TEXTURE(c, d) texture(c, d)\n"
          << "#define texture2D(c, d) texture(c, d)\n"
          << "#define MVPMatrix global.MVP\n"
          << "#define OutputSize (global.OutputSize.xy)\n"
          << "#define InputSize (global.SourceSize.xy)\n"
          << "#define TextureSize (global.SourceSize.xy)\n"
          << "#define OrigInputSize (global.OriginalSize.xy)\n"
          << "#define OrigTextureSize (global.OriginalSize.xy)\n"
          << "#define PassPrev1TextureSize (global.OriginalSize.xy)\n"
          << "#define PassPrev1InputSize (global.OriginalSize.xy)\n"
          << "#define PassPrev2TextureSize (global.OriginalSize.xy)\n"
          << "#define PassPrev2InputSize (global.OriginalSize.xy)\n"
          << "#define PassPrev3TextureSize (global.OriginalSize.xy)\n"
          << "#define PassPrev3InputSize (global.OriginalSize.xy)\n"
          << "#define PassPrev4TextureSize (global.OriginalSize.xy)\n"
          << "#define PassPrev4InputSize (global.OriginalSize.xy)\n"
          << "#define PrevTextureSize (global.OriginalSize.xy)\n"
          << "#define PrevInputSize (global.OriginalSize.xy)\n"
          << (frame_count_is_float ? "#define FrameCount float(global.FrameCount)\n"
                                   : "#define FrameCount int(global.FrameCount)\n")
          << "#define FrameDirection int(global.FrameDirection)\n";
    for (const auto& pn : param_names) {
        slang << "#define " << pn << " (global." << pn << ")\n";
    }

    // Vertex stage
    slang << "\n#pragma stage vertex\n"
          << "layout(location = 0) in vec4 Position;\n"
          << "layout(location = 1) in vec2 _storm_in_texcoord;\n"
          << "#define VertexCoord Position\n"
          << "#define COLOR vec4(1.0)\n"
          << "#define TexCoord vec4(_storm_in_texcoord, 0.0, 1.0)\n";

    if (has_stage_guards) {
        for (const auto& vn : vertex_varying_names) {
            const auto& v = varyings[varying_index[vn]];
            slang << "layout(location = " << v.location << ") ";
            if (!v.interp.empty()) slang << v.interp << " ";
            slang << "out " << v.type << " " << v.name << v.array_suffix << ";\n";
        }
        slang << "\n" << v_body << "\n";
    } else {
        for (const auto& vn : fragment_varying_names) {
            const auto& v = varyings[varying_index[vn]];
            slang << "layout(location = " << v.location << ") ";
            if (!v.interp.empty()) slang << v.interp << " ";
            slang << "out " << v.type << " " << v.name << v.array_suffix << ";\n";
        }
        slang << "\nvoid main() {\n"
              << "    gl_Position = global.MVP * Position;\n";
        for (const auto& vn : fragment_varying_names) {
            const auto& v = varyings[varying_index[vn]];
            if (v.type == "vec2") {
                slang << "    " << v.name << " = _storm_in_texcoord;\n";
            } else if (v.type == "vec4") {
                slang << "    " << v.name << " = vec4(_storm_in_texcoord, 0.0, 1.0);\n";
            }
        }
        slang << "}\n";
    }

    // Fragment stage
    slang << "\n#pragma stage fragment\n"
          << "layout(location = 0) out vec4 FragColor;\n"
          << "#define gl_FragColor FragColor\n"
          << "layout(set = 0, binding = 2) uniform sampler2D Source;\n"
          << "#define Texture Source\n";
    int next_binding = 3;
    if (uses_orig_texture || f_body.find("OrigTexture") != std::string::npos) {
        slang << "layout(set = 0, binding = " << next_binding++ << ") uniform sampler2D Original;\n"
              << "#define OrigTexture Original\n";
    }
    for (const auto& samp : extra_samplers) {
        if (samp == "PrevTexture" || samp == "Prev1Texture") {
            slang << "layout(set = 0, binding = " << next_binding++
                  << ") uniform sampler2D OriginalHistory1;\n"
                  << "#define " << samp << " OriginalHistory1\n";
        } else if (samp.rfind("PassPrev", 0) == 0 && samp.size() >= 10 &&
                   std::isdigit(static_cast<unsigned char>(samp[8]))) {
            const char idx_ch = samp[8];
            slang << "layout(set = 0, binding = " << next_binding++
                  << ") uniform sampler2D PassFeedback" << idx_ch << ";\n"
                  << "#define " << samp << " PassFeedback" << idx_ch << "\n";
        } else {
            slang << "layout(set = 0, binding = " << next_binding++
                  << ") uniform sampler2D " << samp << ";\n";
        }
    }
    for (const auto& vn : fragment_varying_names) {
        const auto& v = varyings[varying_index[vn]];
        slang << "layout(location = " << v.location << ") ";
        if (!v.interp.empty()) slang << v.interp << " ";
        slang << "in " << v.type << " " << v.name << v.array_suffix << ";\n";
    }
    slang << "\n" << f_body << "\n";

    if (!WriteTextFileUtf8(out_slang_path, slang.str())) {
        if (error_out) *error_out = "Failed to write transpiled slang: " + out_slang_path.string();
        return false;
    }
    return true;
}

bool IsPixelGridShaderPath(const std::string& raw_path) {
    const std::string lower = ToLowerStr(raw_path);
    static constexpr const char* kPixelKeywords[] = {
        "dot", "lcd", "handheld", "gameboy", "gb-", "gba", "nds", "3ds",
        "crt", "scanline", "pixellate", "pixel", "xbr", "scalefx", "scalehq",
        "sabr", "eagle", "hqx", "hq2x", "hq3x", "hq4x", "ntsc", "dither",
        "retro", "vba", "dmg", "pocket", "subpixel",
    };
    for (const char* kw : kPixelKeywords) {
        if (lower.find(kw) != std::string::npos) {
            return true;
        }
    }
    return false;
}

bool ShouldUseNearestBlit(const std::string& preset_path, int filter_mode) {
    if (filter_mode == 1) return true;
    if (filter_mode == 2) return false;
    const std::string lower = ToLowerStr(preset_path);
    return lower.find("dot") != std::string::npos || lower.find("nearest") != std::string::npos ||
           lower.find("pixel") != std::string::npos;
}

} // namespace

std::string StormLibrashader::ResolveEffectivePresetPath(const std::string& raw_path,
                                                         int filter_mode_override,
                                                         std::string* error_out) {
    if (raw_path.empty()) {
        return {};
    }
    std::error_code ec;
    const std::filesystem::path src_path(raw_path);
    if (!std::filesystem::exists(src_path, ec)) {
        if (error_out) *error_out = "Shader file not found: " + raw_path;
        return raw_path;
    }

    const std::string ext = ToLowerStr(src_path.extension().string());
    // Fast path: standard .slangp without filter override
    if (ext == ".slangp" && filter_mode_override == 0) {
        return raw_path;
    }

    const auto fsize = static_cast<unsigned long long>(std::filesystem::file_size(src_path, ec));
    const auto fmtime = static_cast<long long>(
        std::filesystem::last_write_time(src_path, ec).time_since_epoch().count());
    const std::string sig = "v1|" + NormalizeForwardSlashes(src_path) + "|" +
                            std::to_string(fsize) + "|" + std::to_string(fmtime) + "|" +
                            std::to_string(filter_mode_override);
    const std::filesystem::path entry_dir = GetShaderTranspileCacheRoot() / Hex64(Fnv1a64(sig));
    const std::filesystem::path out_preset = entry_dir / "preset.slangp";
    if (std::filesystem::exists(out_preset, ec)) {
        return out_preset.string();
    }

    // 1. Standalone .slang -> 1-pass .slangp wrapper
    if (ext == ".slang") {
        const bool filter_linear =
            (filter_mode_override == 2) ||
            (filter_mode_override == 0 && !IsPixelGridShaderPath(raw_path));
        std::ostringstream p;
        p << "shaders = 1\n"
          << "shader0 = \"" << NormalizeForwardSlashes(std::filesystem::absolute(src_path, ec)) << "\"\n"
          << "filter_linear0 = " << (filter_linear ? "true" : "false") << "\n"
          << "scale_type0 = viewport\n";
        if (!WriteTextFileUtf8(out_preset, p.str())) {
            if (error_out) *error_out = "Failed to write .slang wrapper preset";
            return {};
        }
        return out_preset.string();
    }

    // 2. Standalone .glsl (e.g. RetroArch dot.glsl) -> transpile + 1-pass .slangp
    if (ext == ".glsl") {
        const std::filesystem::path out_slang = entry_dir / "pass_0.slang";
        if (!TranspileRetroArchGlslToSlang(src_path, out_slang, error_out)) {
            return {};
        }
        const bool filter_linear =
            (filter_mode_override == 2) ||
            (filter_mode_override == 0 && !IsPixelGridShaderPath(raw_path));
        std::ostringstream p;
        p << "shaders = 1\n"
          << "shader0 = pass_0.slang\n"
          << "filter_linear0 = " << (filter_linear ? "true" : "false") << "\n"
          << "scale_type0 = viewport\n";
        if (!WriteTextFileUtf8(out_preset, p.str())) {
            if (error_out) *error_out = "Failed to write .glsl wrapper preset";
            return {};
        }
        return out_preset.string();
    }

    // 3. .glslp OR .slangp with filter override -> parse & convert/rewrite
    if (ext == ".glslp" || ext == ".slangp") {
        std::string raw_preset;
        if (!ReadTextFileUtf8(src_path, raw_preset)) {
            if (error_out) *error_out = "Failed to read preset: " + raw_path;
            return {};
        }

        // First collect declared LUT texture keys so relative texture paths resolve cleanly
        std::unordered_set<std::string> texture_keys;
        int shader_count = 0;
        {
            std::istringstream iss(raw_preset);
            std::string line;
            while (std::getline(iss, line)) {
                const std::string t = TrimWhitespace(line);
                if (t.empty() || t[0] == '#' || t.rfind("//", 0) == 0) continue;
                const auto eq = t.find('=');
                if (eq == std::string::npos) continue;
                const std::string k = TrimWhitespace(t.substr(0, eq));
                const std::string v = UnquoteValue(t.substr(eq + 1));
                if (k == "shaders") {
                    try { shader_count = std::stoi(v); } catch (...) {}
                } else if (k == "textures") {
                    std::istringstream ts(v);
                    std::string item;
                    while (std::getline(ts, item, ';')) {
                        const std::string tk = TrimWhitespace(item);
                        if (!tk.empty()) texture_keys.insert(tk);
                    }
                }
            }
        }

        std::ostringstream out;
        std::unordered_set<int> filter_keys_written;
        std::istringstream iss(raw_preset);
        std::string line;
        while (std::getline(iss, line)) {
            if (!line.empty() && line.back() == '\r') line.pop_back();
            const std::string t = TrimWhitespace(line);
            if (t.empty() || t.rfind("//", 0) == 0) {
                continue;
            }
            if (t.rfind("#reference", 0) == 0) {
                const std::string ref_rel = UnquoteValue(t.substr(10));
                const std::filesystem::path ref_abs =
                    std::filesystem::absolute(src_path.parent_path() / ref_rel, ec).lexically_normal();
                const std::string resolved_ref =
                    ResolveEffectivePresetPath(ref_abs.string(), filter_mode_override, error_out);
                if (!resolved_ref.empty()) {
                    out << "#reference \"" << NormalizeForwardSlashes(std::filesystem::path(resolved_ref))
                        << "\"\n";
                }
                continue;
            }
            if (t[0] == '#') {
                continue;
            }
            const auto eq = t.find('=');
            if (eq == std::string::npos) {
                out << line << "\n";
                continue;
            }
            const std::string k = TrimWhitespace(t.substr(0, eq));
            const std::string v = UnquoteValue(t.substr(eq + 1));

            // Check shaderN
            if (k.size() > 6 && k.rfind("shader", 0) == 0 &&
                std::all_of(k.begin() + 6, k.end(), [](unsigned char c) { return std::isdigit(c); })) {
                const int pass_idx = std::stoi(k.substr(6));
                const std::filesystem::path pass_src =
                    std::filesystem::absolute(src_path.parent_path() / v, ec).lexically_normal();
                const std::string pass_ext = ToLowerStr(pass_src.extension().string());
                if (pass_ext == ".glsl") {
                    const std::string out_name = "pass_" + std::to_string(pass_idx) + ".slang";
                    if (!TranspileRetroArchGlslToSlang(pass_src, entry_dir / out_name, error_out)) {
                        return {};
                    }
                    out << k << " = " << out_name << "\n";
                } else {
                    out << k << " = \"" << NormalizeForwardSlashes(pass_src) << "\"\n";
                }
                continue;
            }

            // Override filter_linearN if user selected Nearest or Linear
            if (k.size() > 13 && k.rfind("filter_linear", 0) == 0 &&
                std::all_of(k.begin() + 13, k.end(), [](unsigned char c) { return std::isdigit(c); })) {
                const int pass_idx = std::stoi(k.substr(13));
                filter_keys_written.insert(pass_idx);
                if (filter_mode_override == 1) {
                    out << k << " = false\n";
                } else if (filter_mode_override == 2) {
                    out << k << " = true\n";
                } else {
                    out << k << " = " << v << "\n";
                }
                continue;
            }

            // Resolve LUT texture paths
            if (texture_keys.find(k) != texture_keys.end()) {
                const std::filesystem::path tex_abs =
                    std::filesystem::absolute(src_path.parent_path() / v, ec).lexically_normal();
                out << k << " = \"" << NormalizeForwardSlashes(tex_abs) << "\"\n";
                continue;
            }

            out << line << "\n";
        }

        if (filter_mode_override != 0 && shader_count > 0) {
            const char* fval = (filter_mode_override == 2) ? "true" : "false";
            for (int i = 0; i < shader_count; ++i) {
                if (filter_keys_written.find(i) == filter_keys_written.end()) {
                    out << "filter_linear" << i << " = " << fval << "\n";
                }
            }
        }

        if (!WriteTextFileUtf8(out_preset, out.str())) {
            if (error_out) *error_out = "Failed to write converted preset";
            return {};
        }
        return out_preset.string();
    }

    return raw_path;
}

Layout::FramebufferLayout StormLibrashader::ComputeEffectiveSourceLayout(
    const Layout::FramebufferLayout& layout) {
    if (!Settings::values.librashader_enabled.GetValue()) {
        return layout;
    }
    const std::string preset_path = Settings::values.librashader_preset_path.GetValue();
    if (preset_path.empty() || layout.width == 0 || layout.height == 0 || !IsLibraryAvailable()) {
        return layout;
    }

    const int scale_mode = Settings::values.librashader_scale_mode.GetValue();
    if (scale_mode == 4) {
        // Explicit full viewport source
        return layout;
    }

    float mult = 0.0f;
    switch (scale_mode) {
    case 1: mult = 1.0f; break;
    case 2: mult = 2.0f; break;
    case 3: mult = 3.0f; break;
    default: // 0 = Auto: native 1x grid for pixel/handheld/dot/LCD/CRT/upscaler shaders
        if (!IsPixelGridShaderPath(preset_path)) {
            return layout;
        }
        mult = 1.0f;
        break;
    }

    float ref_scale = 0.0f;
    if (layout.top_screen_enabled && layout.top_screen.GetWidth() > 0 &&
        layout.top_screen.GetHeight() > 0) {
        // In FramebufferLayout, is_rotated == true is normal landscape 3DS (400x240); false is upright (240x400)
        const float base_w = layout.is_rotated ? 400.0f : 240.0f;
        const float base_h = layout.is_rotated ? 240.0f : 400.0f;
        ref_scale = std::min(static_cast<float>(layout.top_screen.GetWidth()) / base_w,
                             static_cast<float>(layout.top_screen.GetHeight()) / base_h);
    } else if (layout.bottom_screen_enabled && layout.bottom_screen.GetWidth() > 0 &&
               layout.bottom_screen.GetHeight() > 0) {
        const float base_w = layout.is_rotated ? 320.0f : 240.0f;
        const float base_h = layout.is_rotated ? 240.0f : 320.0f;
        ref_scale = std::min(static_cast<float>(layout.bottom_screen.GetWidth()) / base_w,
                             static_cast<float>(layout.bottom_screen.GetHeight()) / base_h);
    }

    const float downscale = ref_scale / mult;
    if (downscale <= 1.05f) {
        return layout;
    }

    const float inv = 1.0f / downscale;
    Layout::FramebufferLayout scaled = layout;
    scaled.width = std::max<u32>(16u, static_cast<u32>(std::lround(layout.width * inv)));
    scaled.height = std::max<u32>(16u, static_cast<u32>(std::lround(layout.height * inv)));

    auto scale_rect = [&](Common::Rectangle<u32>& r) {
        if (r.GetWidth() == 0 || r.GetHeight() == 0) return;
        const u32 left = std::min<u32>(scaled.width - 1, static_cast<u32>(std::lround(r.left * inv)));
        const u32 top = std::min<u32>(scaled.height - 1, static_cast<u32>(std::lround(r.top * inv)));
        const u32 right = std::clamp<u32>(static_cast<u32>(std::lround(r.right * inv)), left + 1, scaled.width);
        const u32 bottom = std::clamp<u32>(static_cast<u32>(std::lround(r.bottom * inv)), top + 1, scaled.height);
        r = Common::Rectangle<u32>{left, top, right, bottom};
    };
    scale_rect(scaled.top_screen);
    scale_rect(scaled.bottom_screen);
    scale_rect(scaled.additional_screen);
    return scaled;
}

std::vector<LibrashaderParam> StormLibrashader::QueryPresetParameters(
    const std::string& preset_path) {
    std::vector<LibrashaderParam> result;
    if (preset_path.empty()) {
        return result;
    }
    auto& api = GetLibra();
    if (!api.EnsureLoaded() || !api.preset_get_runtime_params || !api.preset_free_runtime_params) {
        return result;
    }

    std::string resolve_err;
    const std::string effective_path = ResolveEffectivePresetPath(
        preset_path, Settings::values.librashader_filter_mode.GetValue(), &resolve_err);
    if (effective_path.empty()) {
        return result;
    }

    libra_preset_ctx_t ctx = nullptr;
    libra_shader_preset_t preset = nullptr;
    PresetCleanupGuard guard{api, ctx, preset};

    if (libra_error_t err = api.preset_ctx_create(&ctx)) {
        api.LogErr("QueryPresetParameters preset_ctx_create", err);
        return result;
    }
    ConfigurePresetContext(api, &ctx, LIBRA_PRESET_CTX_RUNTIME_VULKAN, 16, 9);

    libra_preset_opt_t p_opt{};
    p_opt.version = LIBRASHADER_CURRENT_ABI;
    p_opt.original_aspect_uniforms = true;
    p_opt.frametime_uniforms = true;

    if (libra_error_t err =
            api.preset_create_with_options(effective_path.c_str(), &ctx, &p_opt, &preset)) {
        api.LogErr("QueryPresetParameters preset_create_with_options", err);
        return result;
    }

    libra_preset_param_list_t list{};
    if (libra_error_t err = api.preset_get_runtime_params(&preset, &list)) {
        api.LogErr("QueryPresetParameters preset_get_runtime_params", err);
        return result;
    }

    if (list.parameters && list.length > 0) {
        result.reserve(static_cast<std::size_t>(list.length));
        for (uint64_t i = 0; i < list.length; ++i) {
            const auto& p = list.parameters[i];
            if (!p.name || p.name[0] == '\0') {
                continue;
            }
            LibrashaderParam item;
            item.name = p.name;
            item.description = (p.description && p.description[0] != '\0') ? p.description : p.name;
            item.initial = p.initial;
            item.minimum = p.minimum;
            item.maximum = (p.maximum >= p.minimum) ? p.maximum : p.minimum;
            item.step = (p.step > 0.0f) ? p.step : 0.01f;
            result.push_back(std::move(item));
        }
    }
    if (libra_error_t err = api.preset_free_runtime_params(list)) {
        api.LogErr("QueryPresetParameters preset_free_runtime_params", err);
    }
    return result;
}

#ifdef ENABLE_VULKAN
void StormLibrashader::ResetVulkan() {
    std::scoped_lock lock{impl->mutex};
    if (impl->vk_chain) {
        auto& api = GetLibra();
        if (api.vk_chain_free) {
            api.LogErr("vk_chain_free", api.vk_chain_free(&impl->vk_chain));
        }
        impl->vk_chain = nullptr;
    }
    impl->active_preset.clear();
    impl->applied_params_raw.clear();
    impl->applied_params.clear();
    impl->default_params.clear();
    impl->frame_count = 0;
    impl->has_last_frame_time = false;
}

bool StormLibrashader::ApplyVulkan(vk::Instance instance, vk::PhysicalDevice physical_device,
                                   vk::Device device, vk::Queue queue,
                                   PFN_vkGetInstanceProcAddr get_proc_addr,
                                   vk::CommandBuffer cmdbuf, vk::Image source_image,
                                   vk::Format source_format, u32 source_width, u32 source_height,
                                   vk::Image output_image, vk::Format output_format,
                                   u32 output_width, u32 output_height, u32 frames_in_flight) {
    if (!Settings::values.librashader_enabled.GetValue()) {
        if (impl->vk_chain) {
            ResetVulkan();
        }
        return false;
    }
    const std::string preset_path = Settings::values.librashader_preset_path.GetValue();
    if (preset_path.empty() || source_width == 0 || source_height == 0 || output_width == 0 ||
        output_height == 0) {
        return false;
    }

    auto& api = GetLibra();
    if (!api.EnsureLoaded() || !api.vk_chain_create || !api.vk_chain_frame) {
        GetDiagnostics().Record("Vulkan", false, preset_path, source_width, source_height,
                                output_width, output_height, "librashader library unavailable");
        return false;
    }

    std::scoped_lock lock{impl->mutex};
    const u64 reload_gen = g_reload_generation.load(std::memory_order_acquire);
    if (reload_gen != impl->last_reload_generation) {
        impl->last_reload_generation = reload_gen;
        impl->failed_preset.clear();
    }

    const int filter_mode = Settings::values.librashader_filter_mode.GetValue();
    if (!impl->failed_preset.empty() && impl->failed_preset == preset_path &&
        impl->active_filter_mode == filter_mode) {
        return false;
    }

    if (impl->vk_chain && (impl->active_preset != preset_path ||
                           impl->active_filter_mode != filter_mode || impl->vk_device != device)) {
        if (api.vk_chain_free) {
            api.LogErr("vk_chain_free", api.vk_chain_free(&impl->vk_chain));
        }
        impl->vk_chain = nullptr;
        impl->active_preset.clear();
        impl->active_filter_mode = -1;
        impl->applied_params_raw.clear();
        impl->applied_params.clear();
        impl->default_params.clear();
        impl->frame_count = 0;
        impl->has_last_frame_time = false;
    }

    if (!impl->vk_chain) {
        std::string resolve_err;
        const std::string effective_preset =
            ResolveEffectivePresetPath(preset_path, filter_mode, &resolve_err);
        if (effective_preset.empty()) {
            GetDiagnostics().Record("Vulkan", false, preset_path, source_width, source_height,
                                    output_width, output_height,
                                    resolve_err.empty() ? "Shader conversion failed" : resolve_err);
            impl->failed_preset = preset_path;
            impl->active_filter_mode = filter_mode;
            return false;
        }

        libra_preset_ctx_t ctx = nullptr;
        libra_shader_preset_t preset = nullptr;
        PresetCleanupGuard cleanup_guard{api, ctx, preset};

        if (libra_error_t err = api.preset_ctx_create(&ctx)) {
            const std::string reason = api.DescribeAndFreeErr("preset_ctx_create", err);
            GetDiagnostics().Record("Vulkan", false, preset_path, source_width, source_height,
                                    output_width, output_height, reason);
            impl->failed_preset = preset_path;
            impl->active_filter_mode = filter_mode;
            return false;
        }
        ConfigurePresetContext(api, &ctx, LIBRA_PRESET_CTX_RUNTIME_VULKAN, output_width,
                               output_height);

        libra_preset_opt_t p_opt{};
        p_opt.version = LIBRASHADER_CURRENT_ABI;
        p_opt.original_aspect_uniforms = true;
        p_opt.frametime_uniforms = true;

        if (libra_error_t err =
                api.preset_create_with_options(effective_preset.c_str(), &ctx, &p_opt, &preset)) {
            const std::string reason = api.DescribeAndFreeErr("preset_create_with_options", err);
            GetDiagnostics().Record("Vulkan", false, preset_path, source_width, source_height,
                                    output_width, output_height, reason);
            impl->failed_preset = preset_path;
            impl->active_filter_mode = filter_mode;
            return false;
        }

        ExtractPresetDefaults(api, preset, impl->default_params);

        libra_device_vk_t dev{};
        dev.physical_device = static_cast<VkPhysicalDevice>(physical_device);
        dev.instance = static_cast<VkInstance>(instance);
        dev.device = static_cast<VkDevice>(device);
        dev.queue = static_cast<VkQueue>(queue);
        dev.entry = get_proc_addr;

        filter_chain_vk_opt_t c_opt{};
        c_opt.version = LIBRASHADER_CURRENT_ABI;
        c_opt.frames_in_flight = std::max<u32>(3u, frames_in_flight);
        c_opt.force_no_mipmaps = false;
        c_opt.use_dynamic_rendering = false;
        c_opt.disable_cache = false;

        if (libra_error_t err = api.vk_chain_create(&preset, dev, &c_opt, &impl->vk_chain)) {
            const std::string reason = api.DescribeAndFreeErr("vk_filter_chain_create", err);
            GetDiagnostics().Record("Vulkan", false, preset_path, source_width, source_height,
                                    output_width, output_height, reason);
            impl->failed_preset = preset_path;
            impl->active_filter_mode = filter_mode;
            return false;
        }
        impl->active_preset = preset_path;
        impl->active_filter_mode = filter_mode;
        impl->vk_device = device;
        impl->failed_preset.clear();
        impl->applied_params_raw.clear();
        impl->applied_params.clear();
        impl->frame_count = 0;

        if (api.vk_chain_set_param) {
            impl->SyncParameterOverrides(
                Settings::values.librashader_parameters.GetValue(),
                [&](const char* name, float val) {
                    if (libra_error_t err = api.vk_chain_set_param(&impl->vk_chain, name, val)) {
                        api.LogErr("vk_filter_chain_set_param", err);
                    }
                });
        }
        GetDiagnostics().Record("Vulkan", true, preset_path, source_width, source_height,
                                output_width, output_height, "");
    } else if (api.vk_chain_set_param) {
        impl->SyncParameterOverrides(
            Settings::values.librashader_parameters.GetValue(),
            [&](const char* name, float val) {
                if (libra_error_t err = api.vk_chain_set_param(&impl->vk_chain, name, val)) {
                    api.LogErr("vk_filter_chain_set_param", err);
                }
            });
    }

    const bool resized = (impl->last_src_w != source_width || impl->last_src_h != source_height ||
                          impl->last_dst_w != output_width || impl->last_dst_h != output_height);
    impl->last_src_w = source_width;
    impl->last_src_h = source_height;
    impl->last_dst_w = output_width;
    impl->last_dst_h = output_height;

    const u32 frametime_ms = impl->ComputeFrametimeDeltaMs();
    impl->frame_count++;
    const bool clear_history =
        (impl->frame_count <= 1) || g_clear_history_requested.exchange(false) || resized;

    libra_image_vk_t src{
        .handle = static_cast<VkImage>(source_image),
        .format = static_cast<VkFormat>(source_format),
        .width = source_width,
        .height = source_height,
    };
    libra_image_vk_t dst{
        .handle = static_cast<VkImage>(output_image),
        .format = static_cast<VkFormat>(output_format),
        .width = output_width,
        .height = output_height,
    };
    libra_viewport_t vp{
        .x = 0.0f,
        .y = 0.0f,
        .width = output_width,
        .height = output_height,
    };
    frame_vk_opt_t f_opt{};
    f_opt.version = LIBRASHADER_CURRENT_ABI;
    f_opt.clear_history = clear_history;
    f_opt.frame_direction = 1;
    f_opt.rotation = 0;
    f_opt.total_subframes = 1;
    f_opt.current_subframe = 1;
    f_opt.aspect_ratio =
        static_cast<float>(output_width) / std::max(1.0f, static_cast<float>(output_height));
    f_opt.frames_per_second = 1000.0f / static_cast<float>(frametime_ms);
    f_opt.frametime_delta = frametime_ms;

    if (libra_error_t err = api.vk_chain_frame(&impl->vk_chain, static_cast<VkCommandBuffer>(cmdbuf),
                                               static_cast<size_t>(impl->frame_count), src, dst,
                                               &vp, nullptr, &f_opt)) {
        const std::string reason = api.DescribeAndFreeErr("vk_filter_chain_frame", err);
        GetDiagnostics().Record("Vulkan", false, preset_path, source_width, source_height,
                                output_width, output_height, reason);
        impl->failed_preset = preset_path;
        return false;
    }
    return true;
}
#endif

void StormLibrashader::ResetOpenGL() {
    std::scoped_lock lock{impl->mutex};
    if (impl->gl_chain) {
        auto& api = GetLibra();
        if (api.gl_chain_free) {
            api.LogErr("gl_chain_free", api.gl_chain_free(&impl->gl_chain));
        }
        impl->gl_chain = nullptr;
    }
    if (impl->gl_out_fbo) {
        glDeleteFramebuffers(1, &impl->gl_out_fbo);
        impl->gl_out_fbo = 0;
    }
    if (impl->gl_out_tex) {
        glDeleteTextures(1, &impl->gl_out_tex);
        impl->gl_out_tex = 0;
    }
    impl->gl_out_w = 0;
    impl->gl_out_h = 0;
    impl->active_preset.clear();
    impl->applied_params_raw.clear();
    impl->applied_params.clear();
    impl->default_params.clear();
    impl->frame_count = 0;
    impl->has_last_frame_time = false;
}

bool StormLibrashader::ApplyOpenGL(GLuint source_tex, u32 source_width, u32 source_height,
                                   GLuint output_fbo, u32 output_width, u32 output_height) {
    if (!Settings::values.librashader_enabled.GetValue()) {
        if (impl->gl_chain) {
            ResetOpenGL();
        }
        return false;
    }
    const std::string preset_path = Settings::values.librashader_preset_path.GetValue();
    if (preset_path.empty() || source_tex == 0 || source_width == 0 || source_height == 0 ||
        output_width == 0 || output_height == 0) {
        return false;
    }

    auto& api = GetLibra();
    if (!api.EnsureLoaded() || !api.gl_chain_create || !api.gl_chain_frame) {
        GetDiagnostics().Record("OpenGL", false, preset_path, source_width, source_height,
                                output_width, output_height, "librashader library unavailable");
        return false;
    }

    std::scoped_lock lock{impl->mutex};
    const u64 reload_gen = g_reload_generation.load(std::memory_order_acquire);
    if (reload_gen != impl->last_reload_generation) {
        impl->last_reload_generation = reload_gen;
        impl->failed_preset.clear();
    }

    const int filter_mode = Settings::values.librashader_filter_mode.GetValue();
    if (!impl->failed_preset.empty() && impl->failed_preset == preset_path &&
        impl->active_filter_mode == filter_mode) {
        return false;
    }

    if (impl->gl_chain &&
        (impl->active_preset != preset_path || impl->active_filter_mode != filter_mode)) {
        if (api.gl_chain_free) {
            api.LogErr("gl_chain_free", api.gl_chain_free(&impl->gl_chain));
        }
        impl->gl_chain = nullptr;
        impl->active_preset.clear();
        impl->active_filter_mode = -1;
        impl->applied_params_raw.clear();
        impl->applied_params.clear();
        impl->default_params.clear();
        impl->frame_count = 0;
        impl->has_last_frame_time = false;
    }

    GlStateGuard state_guard;

    if (!impl->gl_chain) {
        std::string resolve_err;
        const std::string effective_preset =
            ResolveEffectivePresetPath(preset_path, filter_mode, &resolve_err);
        if (effective_preset.empty()) {
            GetDiagnostics().Record("OpenGL", false, preset_path, source_width, source_height,
                                    output_width, output_height,
                                    resolve_err.empty() ? "Shader conversion failed" : resolve_err);
            impl->failed_preset = preset_path;
            impl->active_filter_mode = filter_mode;
            return false;
        }

        libra_preset_ctx_t ctx = nullptr;
        libra_shader_preset_t preset = nullptr;
        PresetCleanupGuard cleanup_guard{api, ctx, preset};

        if (libra_error_t err = api.preset_ctx_create(&ctx)) {
            const std::string reason = api.DescribeAndFreeErr("preset_ctx_create", err);
            GetDiagnostics().Record("OpenGL", false, preset_path, source_width, source_height,
                                    output_width, output_height, reason);
            impl->failed_preset = preset_path;
            impl->active_filter_mode = filter_mode;
            return false;
        }
        ConfigurePresetContext(api, &ctx, LIBRA_PRESET_CTX_RUNTIME_GL_CORE, output_width,
                               output_height);

        libra_preset_opt_t p_opt{};
        p_opt.version = LIBRASHADER_CURRENT_ABI;
        p_opt.original_aspect_uniforms = true;
        p_opt.frametime_uniforms = true;

        if (libra_error_t err =
                api.preset_create_with_options(effective_preset.c_str(), &ctx, &p_opt, &preset)) {
            const std::string reason = api.DescribeAndFreeErr("preset_create_with_options", err);
            GetDiagnostics().Record("OpenGL", false, preset_path, source_width, source_height,
                                    output_width, output_height, reason);
            impl->failed_preset = preset_path;
            impl->active_filter_mode = filter_mode;
            return false;
        }

        ExtractPresetDefaults(api, preset, impl->default_params);

#ifdef __ANDROID__
        libra_gl_loader_t loader = reinterpret_cast<libra_gl_loader_t>(&AndroidGlProcLoader);
#elif defined(_WIN32)
        libra_gl_loader_t loader = reinterpret_cast<libra_gl_loader_t>(&WinGlProcLoader);
#else
        libra_gl_loader_t loader = nullptr;
#endif
        filter_chain_gl_opt_t c_opt{};
        c_opt.version = LIBRASHADER_CURRENT_ABI;
        c_opt.glsl_version = 0;
        c_opt.use_dsa = false;
        c_opt.force_no_mipmaps = false;
        c_opt.disable_cache = false;

        libra_error_t err = api.gl_chain_create(&preset, loader, &c_opt, &impl->gl_chain);
#ifdef __ANDROID__
        if (err) {
            api.DescribeAndFreeErr("gl_filter_chain_create(auto)", err);
            for (const u16 gles_ver : {static_cast<u16>(300), static_cast<u16>(320)}) {
                c_opt.glsl_version = gles_ver;
                err = api.gl_chain_create(&preset, loader, &c_opt, &impl->gl_chain);
                if (!err) {
                    break;
                }
                if (gles_ver != 320) {
                    api.DescribeAndFreeErr("gl_filter_chain_create(gles)", err);
                }
            }
        }
#endif
        if (err) {
            const std::string reason = api.DescribeAndFreeErr("gl_filter_chain_create", err);
            GetDiagnostics().Record("OpenGL", false, preset_path, source_width, source_height,
                                    output_width, output_height, reason);
            impl->failed_preset = preset_path;
            impl->active_filter_mode = filter_mode;
            return false;
        }
        impl->active_preset = preset_path;
        impl->active_filter_mode = filter_mode;
        impl->failed_preset.clear();
        impl->applied_params_raw.clear();
        impl->applied_params.clear();
        impl->frame_count = 0;

        if (api.gl_chain_set_param) {
            impl->SyncParameterOverrides(
                Settings::values.librashader_parameters.GetValue(),
                [&](const char* name, float val) {
                    if (libra_error_t err = api.gl_chain_set_param(&impl->gl_chain, name, val)) {
                        api.LogErr("gl_filter_chain_set_param", err);
                    }
                });
        }
        GetDiagnostics().Record("OpenGL", true, preset_path, source_width, source_height,
                                output_width, output_height, "");
    } else if (api.gl_chain_set_param) {
        impl->SyncParameterOverrides(
            Settings::values.librashader_parameters.GetValue(),
            [&](const char* name, float val) {
                if (libra_error_t err = api.gl_chain_set_param(&impl->gl_chain, name, val)) {
                    api.LogErr("gl_filter_chain_set_param", err);
                }
            });
    }

    if (impl->gl_out_tex == 0 || impl->gl_out_w != output_width ||
        impl->gl_out_h != output_height) {
        if (!impl->gl_out_fbo) {
            glGenFramebuffers(1, &impl->gl_out_fbo);
        }
        if (!impl->gl_out_tex) {
            glGenTextures(1, &impl->gl_out_tex);
        }
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, impl->gl_out_tex);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, output_width, output_height, 0, GL_RGBA,
                     GL_UNSIGNED_BYTE, nullptr);
        const GLenum out_filter = ShouldUseNearestBlit(preset_path, filter_mode) ? GL_NEAREST : GL_LINEAR;
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, out_filter);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, out_filter);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_BASE_LEVEL, 0);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, 0);
        glBindFramebuffer(GL_FRAMEBUFFER, impl->gl_out_fbo);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D,
                               impl->gl_out_tex, 0);
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        impl->gl_out_w = output_width;
        impl->gl_out_h = output_height;
    }

    const bool resized = (impl->last_src_w != source_width || impl->last_src_h != source_height ||
                          impl->last_dst_w != output_width || impl->last_dst_h != output_height);
    impl->last_src_w = source_width;
    impl->last_src_h = source_height;
    impl->last_dst_w = output_width;
    impl->last_dst_h = output_height;

    const u32 frametime_ms = impl->ComputeFrametimeDeltaMs();
    impl->frame_count++;
    const bool clear_history =
        (impl->frame_count <= 1) || g_clear_history_requested.exchange(false) || resized;

    libra_image_gl_t src{
        .handle = source_tex,
        .format = GL_RGBA8,
        .width = source_width,
        .height = source_height,
    };
    libra_image_gl_t dst{
        .handle = impl->gl_out_tex,
        .format = GL_RGBA8,
        .width = output_width,
        .height = output_height,
    };
    libra_viewport_t vp{
        .x = 0.0f,
        .y = 0.0f,
        .width = output_width,
        .height = output_height,
    };
    frame_gl_opt_t f_opt{};
    f_opt.version = LIBRASHADER_CURRENT_ABI;
    f_opt.clear_history = clear_history;
    f_opt.frame_direction = 1;
    f_opt.rotation = 0;
    f_opt.total_subframes = 1;
    f_opt.current_subframe = 1;
    f_opt.aspect_ratio =
        static_cast<float>(output_width) / std::max(1.0f, static_cast<float>(output_height));
    f_opt.frames_per_second = 1000.0f / static_cast<float>(frametime_ms);
    f_opt.frametime_delta = frametime_ms;

    if (libra_error_t err = api.gl_chain_frame(
            &impl->gl_chain, static_cast<size_t>(impl->frame_count), src, dst, &vp, nullptr,
            &f_opt)) {
        const std::string reason = api.DescribeAndFreeErr("gl_filter_chain_frame", err);
        GetDiagnostics().Record("OpenGL", false, preset_path, source_width, source_height,
                                output_width, output_height, reason);
        impl->failed_preset = preset_path;
        return false;
    }

    const GLenum blit_filter = ShouldUseNearestBlit(preset_path, filter_mode) ? GL_NEAREST : GL_LINEAR;
    glDisable(GL_SCISSOR_TEST);
    glColorMask(GL_TRUE, GL_TRUE, GL_TRUE, GL_TRUE);
    glBindFramebuffer(GL_READ_FRAMEBUFFER, impl->gl_out_fbo);
    glBindFramebuffer(GL_DRAW_FRAMEBUFFER, output_fbo);
    glBlitFramebuffer(0, 0, output_width, output_height, 0, 0, output_width, output_height,
                      GL_COLOR_BUFFER_BIT, blit_filter);
    return true;
}

} // namespace VideoCore
