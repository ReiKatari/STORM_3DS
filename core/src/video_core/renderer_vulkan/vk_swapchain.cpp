// Copyright 2023-2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv2 or any later version
// Refer to the misc/licenses/gplv2.txt file included.

#include <algorithm>
#include <limits>
#include "common/logging/log.h"
#include "common/microprofile.h"
#include "common/settings.h"
#include "video_core/renderer_vulkan/vk_instance.h"
#include "video_core/renderer_vulkan/vk_swapchain.h"

MICROPROFILE_DEFINE(Vulkan_Acquire, "Vulkan", "Swapchain Acquire", MP_RGB(185, 66, 245));
MICROPROFILE_DEFINE(Vulkan_Present, "Vulkan", "Swapchain Present", MP_RGB(66, 185, 245));

namespace Vulkan {

Swapchain::Swapchain(const Instance& instance_, u32 width, u32 height, vk::SurfaceKHR surface_,
                     bool low_refresh_rate)
    : instance{instance_}, surface{surface_} {
    FindPresentFormat();
    SetPresentMode();
    Create(width, height, surface, low_refresh_rate);
}

Swapchain::~Swapchain() {
    Destroy();
    instance.GetInstance().destroySurfaceKHR(surface);
}

void Swapchain::Create(u32 width_, u32 height_, vk::SurfaceKHR surface_, bool low_refresh_rate_) {
    width = width_;
    height = height_;
    surface = surface_;
    low_refresh_rate = low_refresh_rate_;
    needs_recreation = false;

    Destroy();

    SetPresentMode();
    if (needs_recreation) {
        return;
    }

    SetSurfaceProperties();
    if (needs_recreation || extent.width == 0 || extent.height == 0) {
        needs_recreation = true;
        return;
    }

    const std::array queue_family_indices = {
        instance.GetGraphicsQueueFamilyIndex(),
        instance.GetPresentQueueFamilyIndex(),
    };

    const bool exclusive = queue_family_indices[0] == queue_family_indices[1];
    const u32 queue_family_indices_count = exclusive ? 1u : 2u;
    const vk::SharingMode sharing_mode =
        exclusive ? vk::SharingMode::eExclusive : vk::SharingMode::eConcurrent;
    const vk::SwapchainCreateInfoKHR swapchain_info = {
        .surface = surface,
        .minImageCount = image_count,
        .imageFormat = surface_format.format,
        .imageColorSpace = surface_format.colorSpace,
        .imageExtent = extent,
        .imageArrayLayers = 1,
        .imageUsage = image_usage,
        .imageSharingMode = sharing_mode,
        .queueFamilyIndexCount = queue_family_indices_count,
        .pQueueFamilyIndices = queue_family_indices.data(),
        .preTransform = transform,
        .compositeAlpha = composite_alpha,
        .presentMode = present_mode,
        .clipped = true,
        .oldSwapchain = nullptr,
    };

    try {
        swapchain = instance.GetDevice().createSwapchainKHR(swapchain_info);
    } catch (vk::SurfaceLostKHRError&) {
        LOG_ERROR(Render_Vulkan, "Surface lost during swapchain creation");
        needs_recreation = true;
        return;
    } catch (vk::OutOfDateKHRError&) {
        LOG_WARNING(Render_Vulkan, "Surface out of date during swapchain creation");
        needs_recreation = true;
        return;
    } catch (vk::SystemError& err) {
        LOG_CRITICAL(Render_Vulkan, "{}", err.what());
        throw;
    }

    SetupImages();
    RefreshSemaphores();
}

bool Swapchain::AcquireNextImage() {
    if (needs_recreation || !swapchain) {
        needs_recreation = true;
        return false;
    }

    MICROPROFILE_SCOPE(Vulkan_Acquire);
    const vk::Device device = instance.GetDevice();
    vk::Result result = vk::Result::eErrorUnknown;
    try {
        result = device.acquireNextImageKHR(swapchain, std::numeric_limits<u64>::max(),
                                            image_acquired[frame_index], VK_NULL_HANDLE,
                                            &image_index);
    } catch (const vk::OutOfDateKHRError&) {
        needs_recreation = true;
        return false;
    } catch (const vk::SurfaceLostKHRError&) {
        needs_recreation = true;
        return false;
    } catch (const vk::SystemError& err) {
        LOG_WARNING(Render_Vulkan, "Swapchain acquire threw error {}; recreating", err.what());
        needs_recreation = true;
        return false;
    }

    switch (result) {
    case vk::Result::eSuccess:
        break;
    case vk::Result::eSuboptimalKHR:
#ifdef ANDROID
        // Android SurfaceFlinger reports eSuboptimalKHR whenever identity preTransform differs from
        // device currentTransform; keep presenting without triggering swapchain recreation stalls.
        break;
#else
        needs_recreation = true;
        break;
#endif
    case vk::Result::eErrorSurfaceLostKHR:
    case vk::Result::eErrorOutOfDateKHR:
        needs_recreation = true;
        break;
    default:
        LOG_WARNING(Render_Vulkan, "Swapchain acquire returned unexpected result {}; recreating",
                    vk::to_string(result));
        needs_recreation = true;
        break;
    }

    return !needs_recreation;
}

void Swapchain::Present() {
    if (needs_recreation || !swapchain) {
        needs_recreation = true;
        return;
    }

    const vk::PresentInfoKHR present_info = {
        .waitSemaphoreCount = 1,
        .pWaitSemaphores = &present_ready[image_index],
        .swapchainCount = 1,
        .pSwapchains = &swapchain,
        .pImageIndices = &image_index,
    };

    MICROPROFILE_SCOPE(Vulkan_Present);
    try {
        const vk::Result result = instance.GetPresentQueue().presentKHR(present_info);
#ifdef ANDROID
        if (result == vk::Result::eErrorOutOfDateKHR ||
            result == vk::Result::eErrorSurfaceLostKHR) {
#else
        if (result == vk::Result::eSuboptimalKHR || result == vk::Result::eErrorOutOfDateKHR ||
            result == vk::Result::eErrorSurfaceLostKHR) {
#endif
            needs_recreation = true;
            return;
        }
    } catch (vk::OutOfDateKHRError&) {
        needs_recreation = true;
        return;
    } catch (vk::SurfaceLostKHRError&) {
        needs_recreation = true;
        return;
    } catch (const vk::SystemError& err) {
        LOG_WARNING(Render_Vulkan, "Swapchain presentation failed ({}); recreating", err.what());
        needs_recreation = true;
        return;
    }

    frame_index = (frame_index + 1) % image_count;
}

void Swapchain::FindPresentFormat() {
    std::vector<vk::SurfaceFormatKHR> formats;
    try {
        formats = instance.GetPhysicalDevice().getSurfaceFormatsKHR(surface);
    } catch (const vk::SystemError& err) {
        LOG_WARNING(Render_Vulkan, "Failed to query surface formats ({}); using RGBA8 fallback",
                    err.what());
    }

    if (formats.empty() || formats[0].format == vk::Format::eUndefined) {
        surface_format.format = vk::Format::eR8G8B8A8Unorm;
        surface_format.colorSpace = vk::ColorSpaceKHR::eSrgbNonlinear;
        return;
    }

    const auto is_abgr = [](vk::Format fmt) {
        return fmt == vk::Format::eA8B8G8R8UnormPack32 ||
               fmt == vk::Format::eA8B8G8R8SrgbPack32 ||
               fmt == vk::Format::eA8B8G8R8SnormPack32 ||
               fmt == vk::Format::eA8B8G8R8UscaledPack32 ||
               fmt == vk::Format::eA8B8G8R8SscaledPack32 ||
               fmt == vk::Format::eA8B8G8R8UintPack32 ||
               fmt == vk::Format::eA8B8G8R8SintPack32;
    };

    std::vector<vk::SurfaceFormatKHR> candidates;
    candidates.reserve(formats.size());
    for (const auto& sformat : formats) {
        if (!is_abgr(sformat.format)) {
            candidates.push_back(sformat);
        }
    }
    if (candidates.empty()) {
        candidates = formats;
    }

    constexpr std::array preferred_formats = {
        vk::Format::eR8G8B8A8Unorm,
        vk::Format::eB8G8R8A8Unorm,
        vk::Format::eR8G8B8A8Srgb,
        vk::Format::eB8G8R8A8Srgb,
        vk::Format::eR5G6B5UnormPack16,
    };

    for (const vk::Format preferred : preferred_formats) {
        for (const auto& sformat : candidates) {
            if (sformat.format == preferred) {
                surface_format = sformat;
                return;
            }
        }
    }

    surface_format = candidates[0];
    LOG_WARNING(Render_Vulkan, "Using fallback swapchain format {}",
                vk::to_string(surface_format.format));
}

void Swapchain::SetPresentMode() {
    std::vector<vk::PresentModeKHR> modes;
    try {
        modes = instance.GetPhysicalDevice().getSurfacePresentModesKHR(surface);
    } catch (vk::SurfaceLostKHRError&) {
        LOG_ERROR(Render_Vulkan, "Surface lost during swapchain creation");
        needs_recreation = true;
        return;
    }

    const bool use_vsync = Settings::values.use_vsync.GetValue();
    const auto find_mode = [&modes](vk::PresentModeKHR requested) {
        const auto it =
            std::find_if(modes.begin(), modes.end(),
                         [&requested](vk::PresentModeKHR mode) { return mode == requested; });

        return it != modes.end();
    };

    present_mode = vk::PresentModeKHR::eFifo;
    const bool has_immediate = find_mode(vk::PresentModeKHR::eImmediate);
    const bool has_mailbox = find_mode(vk::PresentModeKHR::eMailbox);
    if (!has_immediate && !has_mailbox) {
        LOG_WARNING(Render_Vulkan, "Forcing Fifo present mode as no alternatives are available");
        return;
    }

    // If the user has disabled vsync use immediate mode for the least latency.
    // This may have screen tearing.
    if (!use_vsync) {
        present_mode =
            has_immediate ? vk::PresentModeKHR::eImmediate : vk::PresentModeKHR::eMailbox;
        return;
    }

    const auto frame_limit = Settings::GetFrameLimit();

    // If vsync is enabled attempt to use mailbox mode in case the user wants to speedup/slowdown
    // the game. If mailbox is not available use immediate and warn about it.
    if (use_vsync &&
        (frame_limit > 100 || frame_limit == 0 || low_refresh_rate)) { // 0 = unthrottled
        present_mode = has_mailbox ? vk::PresentModeKHR::eMailbox : vk::PresentModeKHR::eImmediate;
        if (!has_mailbox) {
            LOG_WARNING(
                Render_Vulkan,
                "Vsync enabled while frame limiting and no mailbox support, expect tearing");
        }
        return;
    }
}

void Swapchain::SetSurfaceProperties() {
    vk::SurfaceCapabilitiesKHR capabilities;
    try {
        capabilities = instance.GetPhysicalDevice().getSurfaceCapabilitiesKHR(surface);
    } catch (vk::SurfaceLostKHRError&) {
        LOG_ERROR(Render_Vulkan, "Surface lost during swapchain creation");
        needs_recreation = true;
        return;
    } catch (const vk::SystemError& err) {
        LOG_WARNING(Render_Vulkan, "Failed to query surface capabilities ({}); recreating",
                    err.what());
        needs_recreation = true;
        return;
    }

#ifdef ANDROID
    // Prefer identity transform on Android whenever supported so SurfaceFlinger handles display
    // rotation without rotating or clipping landscape frames on MTK/Mali drivers.
    transform = (capabilities.supportedTransforms & vk::SurfaceTransformFlagBitsKHR::eIdentity)
                    ? vk::SurfaceTransformFlagBitsKHR::eIdentity
                    : capabilities.currentTransform;
#else
    // Prefer identity transform when supported and compatible with surface extents; fall back to
    // currentTransform when rotated landscape extents require pre-rotation alignment.
    const bool identity_fits =
        (capabilities.supportedTransforms & vk::SurfaceTransformFlagBitsKHR::eIdentity) &&
        width <= capabilities.maxImageExtent.width &&
        height <= capabilities.maxImageExtent.height;
    transform = identity_fits ? vk::SurfaceTransformFlagBitsKHR::eIdentity
                              : capabilities.currentTransform;
#endif

    extent = capabilities.currentExtent;
    if (capabilities.currentExtent.width == std::numeric_limits<u32>::max() ||
        capabilities.currentExtent.height == std::numeric_limits<u32>::max() ||
        transform != capabilities.currentTransform) {
        extent.width = std::max(capabilities.minImageExtent.width,
                                std::min(capabilities.maxImageExtent.width, width));
        extent.height = std::max(capabilities.minImageExtent.height,
                                 std::min(capabilities.maxImageExtent.height, height));
    }
    if (extent.width == 0 || extent.height == 0) {
        needs_recreation = true;
        return;
    }

    const vk::ImageUsageFlags desired_usage = vk::ImageUsageFlagBits::eColorAttachment |
                                              vk::ImageUsageFlagBits::eTransferSrc |
                                              vk::ImageUsageFlagBits::eTransferDst;
    image_usage =
        (desired_usage & capabilities.supportedUsageFlags) | vk::ImageUsageFlagBits::eColorAttachment;

    // Cap swapchain images to 3 (or minImageCount) to avoid an extra frame of input latency
    image_count = std::max(capabilities.minImageCount, 3u);
    if (capabilities.maxImageCount > 0) {
        image_count = std::min(image_count, capabilities.maxImageCount);
    }

    constexpr std::array alpha_candidates = {
        vk::CompositeAlphaFlagBitsKHR::eOpaque,
        vk::CompositeAlphaFlagBitsKHR::eInherit,
        vk::CompositeAlphaFlagBitsKHR::ePreMultiplied,
        vk::CompositeAlphaFlagBitsKHR::ePostMultiplied,
    };
    composite_alpha = vk::CompositeAlphaFlagBitsKHR::eOpaque;
    for (const auto candidate : alpha_candidates) {
        if (capabilities.supportedCompositeAlpha & candidate) {
            composite_alpha = candidate;
            break;
        }
    }
}

void Swapchain::Destroy() {
    vk::Device device = instance.GetDevice();
    if (swapchain) {
        device.destroySwapchainKHR(swapchain);
        swapchain = VK_NULL_HANDLE;
    }
    for (vk::Semaphore semaphore : image_acquired) {
        if (semaphore) {
            device.destroySemaphore(semaphore);
        }
    }
    for (vk::Semaphore semaphore : present_ready) {
        if (semaphore) {
            device.destroySemaphore(semaphore);
        }
    }
    image_acquired.clear();
    present_ready.clear();
}

void Swapchain::RefreshSemaphores() {
    const vk::Device device = instance.GetDevice();
    image_acquired.resize(image_count);
    present_ready.resize(image_count);

    for (vk::Semaphore& semaphore : image_acquired) {
        semaphore = device.createSemaphore({});
    }
    for (vk::Semaphore& semaphore : present_ready) {
        semaphore = device.createSemaphore({});
    }

    if (instance.HasDebuggingToolAttached()) {
        for (u32 i = 0; i < image_count; ++i) {
            SetObjectName(device, image_acquired[i], "Swapchain Semaphore: image_acquired {}", i);
            SetObjectName(device, present_ready[i], "Swapchain Semaphore: present_ready {}", i);
        }
    }
}

void Swapchain::SetupImages() {
    vk::Device device = instance.GetDevice();
    images = device.getSwapchainImagesKHR(swapchain);
    image_count = static_cast<u32>(images.size());

    if (instance.HasDebuggingToolAttached()) {
        for (u32 i = 0; i < image_count; ++i) {
            SetObjectName(device, images[i], "Swapchain Image {}", i);
        }
    }
}

} // namespace Vulkan
