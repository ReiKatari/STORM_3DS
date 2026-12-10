// Copyright 2023-2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv2 or any later version
// Refer to the misc/licenses/gplv2.txt file included.

#include <thread>
#include "common/microprofile.h"
#include "common/settings.h"
#include "common/thread.h"
#include "core/frontend/emu_window.h"
#include "video_core/renderer_vulkan/vk_instance.h"
#include "video_core/renderer_vulkan/vk_platform.h"
#include "video_core/renderer_vulkan/vk_present_window.h"
#include "video_core/renderer_vulkan/vk_scheduler.h"
#include "video_core/renderer_vulkan/vk_swapchain.h"
#include "vk_platform.h"

#include <vk_mem_alloc.h>
#ifdef ANDROID
#include <android/native_window.h>
#include <sys/resource.h>
#endif

MICROPROFILE_DEFINE(Vulkan_WaitPresent, "Vulkan", "Wait For Present", MP_RGB(128, 128, 128));

namespace Vulkan {

namespace {

bool CanBlitToSwapchain(const vk::PhysicalDevice& physical_device, vk::Format format) {
    const vk::FormatProperties props{physical_device.getFormatProperties(format)};
    return static_cast<bool>(props.optimalTilingFeatures & vk::FormatFeatureFlagBits::eBlitDst);
}

[[nodiscard]] vk::ImageSubresourceLayers MakeImageSubresourceLayers() {
    return vk::ImageSubresourceLayers{
        .aspectMask = vk::ImageAspectFlagBits::eColor,
        .mipLevel = 0,
        .baseArrayLayer = 0,
        .layerCount = 1,
    };
}

[[nodiscard]] vk::ImageBlit MakeImageBlit(s32 frame_width, s32 frame_height, s32 swapchain_width,
                                          s32 swapchain_height) {
    return vk::ImageBlit{
        .srcSubresource = MakeImageSubresourceLayers(),
        .srcOffsets =
            std::array{
                vk::Offset3D{
                    .x = 0,
                    .y = 0,
                    .z = 0,
                },
                vk::Offset3D{
                    .x = frame_width,
                    .y = frame_height,
                    .z = 1,
                },
            },
        .dstSubresource = MakeImageSubresourceLayers(),
        .dstOffsets =
            std::array{
                vk::Offset3D{
                    .x = 0,
                    .y = 0,
                    .z = 0,
                },
                vk::Offset3D{
                    .x = swapchain_width,
                    .y = swapchain_height,
                    .z = 1,
                },
            },
    };
}

[[nodiscard]] vk::ImageCopy MakeImageCopy(u32 frame_width, u32 frame_height, u32 swapchain_width,
                                          u32 swapchain_height) {
    return vk::ImageCopy{
        .srcSubresource = MakeImageSubresourceLayers(),
        .srcOffset =
            vk::Offset3D{
                .x = 0,
                .y = 0,
                .z = 0,
            },
        .dstSubresource = MakeImageSubresourceLayers(),
        .dstOffset =
            vk::Offset3D{
                .x = 0,
                .y = 0,
                .z = 0,
            },
        .extent =
            vk::Extent3D{
                .width = std::min(frame_width, swapchain_width),
                .height = std::min(frame_height, swapchain_height),
                .depth = 1,
            },
    };
}

} // Anonymous namespace

PresentWindow::PresentWindow(Frontend::EmuWindow& emu_window_, const Instance& instance_,
                             Scheduler& scheduler_, bool low_refresh_rate_)
    : emu_window{emu_window_}, instance{instance_}, scheduler{scheduler_},
      low_refresh_rate{low_refresh_rate_},
      surface{CreateSurface(instance.GetInstance(), emu_window)}, next_surface{surface},
      swapchain{instance, emu_window.GetFramebufferLayout().width,
                emu_window.GetFramebufferLayout().height, surface, low_refresh_rate_},
      graphics_queue{instance.GetGraphicsQueue()}, present_renderpass{CreateRenderpass()},
      vsync_enabled{Settings::values.use_vsync.GetValue()},
      blit_supported{
          CanBlitToSwapchain(instance.GetPhysicalDevice(), swapchain.GetSurfaceFormat().format)},
      use_present_thread{Settings::values.async_presentation.GetValue()},
      last_render_surface{emu_window.GetWindowInfo().render_surface} {

    const u32 num_images = swapchain.GetImageCount();
    const vk::Device device = instance.GetDevice();

    const vk::CommandPoolCreateInfo pool_info = {
        .flags = vk::CommandPoolCreateFlagBits::eResetCommandBuffer |
                 vk::CommandPoolCreateFlagBits::eTransient,
        .queueFamilyIndex = instance.GetGraphicsQueueFamilyIndex(),
    };
    command_pool = device.createCommandPool(pool_info);

    const vk::CommandBufferAllocateInfo alloc_info = {
        .commandPool = command_pool,
        .level = vk::CommandBufferLevel::ePrimary,
        .commandBufferCount = num_images * 2u,
    };
    const std::vector command_buffers = device.allocateCommandBuffers(alloc_info);
    fg_to_real_semaphore = device.createSemaphore({});
    fg_fence = device.createFence({});

    swap_chain.resize(num_images);
    for (u32 i = 0; i < num_images; i++) {
        Frame& frame = swap_chain[i];
        frame.cmdbuf = command_buffers[i];
        frame.fg_cmdbuf = command_buffers[num_images + i];
        frame.render_ready = device.createSemaphore({});
        frame.present_done = device.createFence({.flags = vk::FenceCreateFlagBits::eSignaled});
        free_queue.push(&frame);
    }

    if (instance.HasDebuggingToolAttached()) {
        for (u32 i = 0; i < num_images; ++i) {
            SetObjectName(device, swap_chain[i].cmdbuf, "Swapchain Command Buffer {}", i);
            SetObjectName(device, swap_chain[i].render_ready,
                          "Swapchain Semaphore: render_ready {}", i);
            SetObjectName(device, swap_chain[i].present_done, "Swapchain Fence: present_done {}",
                          i);
        }
    }

    if (use_present_thread) {
        present_thread = std::jthread([this](std::stop_token token) { PresentThread(token); });
    }
}

PresentWindow::~PresentWindow() {
    {
        std::scoped_lock lock{recreate_surface_mutex};
        shutting_down.store(true);
    }
    if (present_thread.joinable()) {
        present_thread.request_stop();
    }
    frame_cv.notify_all();
    recreate_surface_cv.notify_all();
    free_cv.notify_all();
    if (present_thread.joinable()) {
        present_thread.join();
    }
    scheduler.Finish();
    const vk::Device device = instance.GetDevice();
    if (fg_fence_pending && fg_fence) {
        for (int attempt = 0; attempt < 20; ++attempt) {
            const vk::Result r = device.waitForFences(fg_fence, true, 50'000'000ULL);
            if (r == vk::Result::eSuccess) {
                break;
            }
            if (r != vk::Result::eTimeout && r != vk::Result::eErrorInitializationFailed) {
                break;
            }
        }
        fg_fence_pending = false;
    }
    {
        std::scoped_lock submit_lock{scheduler.submit_mutex};
        try {
            graphics_queue.waitIdle();
        } catch (...) {
        }
    }
    fsr3_frame_gen.reset();
    fsr_upscaler.reset();
    if (fg_to_real_semaphore) {
        device.destroySemaphore(fg_to_real_semaphore);
        fg_to_real_semaphore = nullptr;
    }
    if (fg_fence) {
        device.destroyFence(fg_fence);
        fg_fence = nullptr;
    }
    // If the window is destroyed before the next_surface is
    // consumed, make sure to destroy it here to prevent a
    // resource leak.
    if (next_surface && next_surface != surface) {
        instance.GetInstance().destroySurfaceKHR(next_surface);
        next_surface = vk::SurfaceKHR{};
    }
    device.destroyCommandPool(command_pool);
    device.destroyRenderPass(present_renderpass);
    for (auto& frame : swap_chain) {
        device.destroyImageView(frame.image_view);
        device.destroyFramebuffer(frame.framebuffer);
        device.destroySemaphore(frame.render_ready);
        device.destroyFence(frame.present_done);
        vmaDestroyImage(instance.GetAllocator(), frame.image, frame.allocation);
    }
}

void PresentWindow::RecreateFrame(Frame* frame, u32 width, u32 height) {
    vk::Device device = instance.GetDevice();
    if (frame->framebuffer) {
        device.destroyFramebuffer(frame->framebuffer);
    }
    if (frame->image_view) {
        device.destroyImageView(frame->image_view);
    }
    if (frame->image) {
        vmaDestroyImage(instance.GetAllocator(), frame->image, frame->allocation);
    }

    const vk::Format format = swapchain.GetSurfaceFormat().format;
    const vk::ImageCreateInfo image_info = {
        .imageType = vk::ImageType::e2D,
        .format = format,
        .extent = {width, height, 1},
        .mipLevels = 1,
        .arrayLayers = 1,
        .samples = vk::SampleCountFlagBits::e1,
        .usage = vk::ImageUsageFlagBits::eColorAttachment | vk::ImageUsageFlagBits::eTransferSrc |
                 vk::ImageUsageFlagBits::eSampled,
    };

    const VmaAllocationCreateInfo alloc_info = {
        .flags = VMA_ALLOCATION_CREATE_WITHIN_BUDGET_BIT,
        .usage = VMA_MEMORY_USAGE_AUTO_PREFER_DEVICE,
        .requiredFlags = 0,
        .preferredFlags = 0,
        .pool = VK_NULL_HANDLE,
        .pUserData = nullptr,
    };

    VkImage unsafe_image{};
    VkImageCreateInfo unsafe_image_info = static_cast<VkImageCreateInfo>(image_info);

    VkResult result = vmaCreateImage(instance.GetAllocator(), &unsafe_image_info, &alloc_info,
                                     &unsafe_image, &frame->allocation, nullptr);
    if (result != VK_SUCCESS) [[unlikely]] {
        LOG_CRITICAL(Render_Vulkan, "Failed allocating texture with error {}", result);
        UNREACHABLE();
    }
    frame->image = vk::Image{unsafe_image};

    const vk::ImageViewCreateInfo view_info = {
        .image = frame->image,
        .viewType = vk::ImageViewType::e2D,
        .format = format,
        .subresourceRange{
            .aspectMask = vk::ImageAspectFlagBits::eColor,
            .baseMipLevel = 0,
            .levelCount = 1,
            .baseArrayLayer = 0,
            .layerCount = 1,
        },
    };
    frame->image_view = device.createImageView(view_info);

    const vk::FramebufferCreateInfo framebuffer_info = {
        .renderPass = present_renderpass,
        .attachmentCount = 1,
        .pAttachments = &frame->image_view,
        .width = width,
        .height = height,
        .layers = 1,
    };
    frame->framebuffer = instance.GetDevice().createFramebuffer(framebuffer_info);

    frame->width = width;
    frame->height = height;
}

Frame* PresentWindow::GetRenderFrame() {
    MICROPROFILE_SCOPE(Vulkan_WaitPresent);

    // Wait for free presentation frames
    std::unique_lock lock{free_mutex};
    free_cv.wait(lock, [this] { return !free_queue.empty(); });

    // Take the frame from the queue
    Frame* frame = free_queue.front();
    free_queue.pop();

    vk::Device device = instance.GetDevice();
    vk::Result result{};

    const auto wait = [&]() {
        result = device.waitForFences(frame->present_done, false, 50'000'000ULL);
        return result;
    };

    // Wait for the presentation to be finished so all frame resources are free
    u32 timeout_count = 0;
    while (wait() != vk::Result::eSuccess) {
        if (shutting_down.load()) {
            break;
        }
        if (result == vk::Result::eTimeout) {
            if (++timeout_count >= 40) {
                break;
            }
            continue;
        }
        if (result == vk::Result::eErrorInitializationFailed) {
            continue;
        }
        break;
    }

    if (result == vk::Result::eSuccess) {
        device.resetFences(frame->present_done);
    }
    return frame;
}

void PresentWindow::Present(Frame* frame) {
    if (!use_present_thread) {
        scheduler.WaitWorker();
        CopyToSwapchain(frame);
        std::unique_lock lock{free_mutex};
        free_queue.push(frame);
        return;
    }

    scheduler.Record([this, frame](vk::CommandBuffer) {
        std::unique_lock lock{queue_mutex};
        present_queue.push(frame);
        frame_cv.notify_one();
    });
}

void PresentWindow::WaitPresent() {
    if (!use_present_thread) {
        return;
    }

    // Wait for the present queue to be empty
    {
        std::unique_lock queue_lock{queue_mutex};
        frame_cv.wait(queue_lock, [this] { return present_queue.empty(); });
    }

    // The above condition will be satisfied when the last frame is taken from the queue.
    // To ensure that frame has been presented as well take hold of the swapchain
    // mutex.
    std::scoped_lock swapchain_lock{swapchain_mutex};
}

void PresentWindow::PresentThread(std::stop_token token) {
    Common::SetCurrentThreadName("VulkanPresent");
#ifdef ANDROID
    setpriority(PRIO_PROCESS, 0, -8);
#endif
    while (!token.stop_requested()) {
        std::unique_lock lock{queue_mutex};

        // Wait for presentation frames
        Common::CondvarWait(frame_cv, lock, token, [this] { return !present_queue.empty(); });
        if (token.stop_requested()) {
            return;
        }

        // Take the frame and notify anyone waiting
        Frame* frame = present_queue.front();
        present_queue.pop();
        frame_cv.notify_one();

        // By exchanging the lock ownership we take the swapchain lock
        // before the queue lock goes out of scope. This way the swapchain
        // lock in WaitPresent is guaranteed to occur after here.
        std::exchange(lock, std::unique_lock{swapchain_mutex});

        CopyToSwapchain(frame);

        // Free the frame for reuse
        std::scoped_lock fl{free_mutex};
        free_queue.push(frame);
        free_cv.notify_one();
    }
}

void PresentWindow::NotifySurfaceChanged() {
#ifdef ANDROID
    std::scoped_lock lock{recreate_surface_mutex};

    // surfaceChanged() may notify us that a surface has changed
    // for the same surface multiple times. If that is the case
    // skip creating the surface again as that would cause a
    // vulkan ErrorNativeWindowInUseKHR.
    void* const render_surface = emu_window.GetWindowInfo().render_surface;
    if (render_surface == nullptr) {
        last_render_surface = nullptr;
        surface_needs_recreate = false;
        return;
    }
    if (render_surface == last_render_surface) {
        surface_needs_recreate = true;
        recreate_surface_cv.notify_one();
        return;
    }
    last_render_surface = render_surface;

    // If an earlier notification produced a surface that CopyToSwapchain() has not consumed yet,
    // release it rather than just overwritting its handle and causing a leak.
    if (next_surface && next_surface != surface) {
        instance.GetInstance().destroySurfaceKHR(next_surface);
        next_surface = vk::SurfaceKHR{};
    }

    next_surface = CreateSurface(instance.GetInstance(), emu_window);
    surface_needs_recreate = true;
    recreate_surface_cv.notify_one();
#endif
}

void PresentWindow::CopyToSwapchain(Frame* frame) {
    const auto recreate_swapchain = [&] {
#ifdef ANDROID
        {
            std::unique_lock lock{recreate_surface_mutex};
            if (surface != next_surface) {
                surface = next_surface;
            }
            if (!surface && !shutting_down.load()) {
                recreate_surface_cv.wait_for(lock, std::chrono::milliseconds(250), [this]() {
                    return next_surface != nullptr || surface != nullptr ||
                           surface_needs_recreate || shutting_down.load();
                });
                if (surface != next_surface) {
                    surface = next_surface;
                }
            }
            if (shutting_down.load() || !surface) {
                return;
            }
            surface_needs_recreate = false;
        }
#endif
        std::scoped_lock submit_lock{scheduler.submit_mutex};
        graphics_queue.waitIdle();
        fg_fence_pending = false;
        if (surface) {
            u32 target_w = frame->width;
            u32 target_h = frame->height;
#ifdef ANDROID
            if (last_render_surface != nullptr) {
                auto* nw = static_cast<ANativeWindow*>(last_render_surface);
                const int nw_w = ANativeWindow_getWidth(nw);
                const int nw_h = ANativeWindow_getHeight(nw);
                if (nw_w > 0 && nw_h > 0) {
                    target_w = static_cast<u32>(nw_w);
                    target_h = static_cast<u32>(nw_h);
                }
            }
#endif
            swapchain.Create(target_w, target_h, surface, low_refresh_rate);
        }
        if (fsr_upscaler) {
            fsr_upscaler->ResetHistory();
        }
        if (fsr3_frame_gen) {
            fsr3_frame_gen->Reset();
        }
        has_last_frame_time = false;
        fg_fifo_slow_streak = 0;
        fg_cooldown_frames = 0;
    };

    const bool use_vsync = Settings::values.use_vsync.GetValue();
    const bool vsync_changed = vsync_enabled != use_vsync;
#ifndef ANDROID
    const bool size_changed =
        swapchain.GetWidth() != frame->width || swapchain.GetHeight() != frame->height;
#else
    bool size_changed = false;
    {
        std::scoped_lock lock{recreate_surface_mutex};
        if (surface_needs_recreate) {
            size_changed = true;
        } else if (last_render_surface != nullptr) {
            auto* nw = static_cast<ANativeWindow*>(last_render_surface);
            const int nw_w = ANativeWindow_getWidth(nw);
            const int nw_h = ANativeWindow_getHeight(nw);
            if (nw_w > 0 && nw_h > 0 &&
                (static_cast<u32>(nw_w) != swapchain.GetWidth() ||
                 static_cast<u32>(nw_h) != swapchain.GetHeight())) {
                size_changed = true;
            }
        }
    }
#endif
    if (vsync_changed || size_changed) [[unlikely]] {
        vsync_enabled = use_vsync;
        recreate_swapchain();
    }

    while (!swapchain.AcquireNextImage()) {
        recreate_swapchain();
        if (shutting_down.load() || !swapchain.GetHandle()) {
            return;
        }
    }

    const vk::Image swapchain_image = swapchain.Image();

    const vk::CommandBufferBeginInfo begin_info = {
        .flags = vk::CommandBufferUsageFlagBits::eOneTimeSubmit,
    };
    const vk::CommandBuffer cmdbuf = frame->cmdbuf;
    cmdbuf.begin(begin_info);

    const vk::Extent2D extent = swapchain.GetExtent();
    const bool use_libra = Settings::values.librashader_enabled.GetValue() &&
                           !Settings::values.librashader_preset_path.GetValue().empty();
    bool libra_rendered = false;

    if (use_libra) {
        const std::array libra_pre_barriers{
            vk::ImageMemoryBarrier{
                .srcAccessMask = vk::AccessFlagBits::eNone,
                .dstAccessMask = vk::AccessFlagBits::eColorAttachmentWrite,
                .oldLayout = vk::ImageLayout::eUndefined,
                .newLayout = vk::ImageLayout::eColorAttachmentOptimal,
                .srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                .dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                .image = swapchain_image,
                .subresourceRange{
                    .aspectMask = vk::ImageAspectFlagBits::eColor,
                    .baseMipLevel = 0,
                    .levelCount = 1,
                    .baseArrayLayer = 0,
                    .layerCount = VK_REMAINING_ARRAY_LAYERS,
                },
            },
            vk::ImageMemoryBarrier{
                .srcAccessMask = vk::AccessFlagBits::eColorAttachmentWrite,
                .dstAccessMask = vk::AccessFlagBits::eShaderRead,
                .oldLayout = vk::ImageLayout::eTransferSrcOptimal,
                .newLayout = vk::ImageLayout::eShaderReadOnlyOptimal,
                .srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                .dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                .image = frame->image,
                .subresourceRange{
                    .aspectMask = vk::ImageAspectFlagBits::eColor,
                    .baseMipLevel = 0,
                    .levelCount = 1,
                    .baseArrayLayer = 0,
                    .layerCount = VK_REMAINING_ARRAY_LAYERS,
                },
            },
        };
        cmdbuf.pipelineBarrier(vk::PipelineStageFlagBits::eColorAttachmentOutput,
                               vk::PipelineStageFlagBits::eFragmentShader |
                                   vk::PipelineStageFlagBits::eColorAttachmentOutput,
                               vk::DependencyFlagBits::eByRegion, {}, {}, libra_pre_barriers);

        const vk::Format fmt = swapchain.GetSurfaceFormat().format;
        libra_rendered = librashader.ApplyVulkan(
            instance.GetInstance(), instance.GetPhysicalDevice(), instance.GetDevice(),
            graphics_queue, VULKAN_HPP_DEFAULT_DISPATCHER.vkGetInstanceProcAddr, cmdbuf,
            frame->image, fmt, frame->width, frame->height, swapchain_image, fmt, extent.width,
            extent.height, std::max<u32>(3u, swapchain.GetImageCount()));

        if (libra_rendered) {
            const vk::ImageMemoryBarrier libra_post_barrier{
                .srcAccessMask = vk::AccessFlagBits::eColorAttachmentWrite,
                .dstAccessMask = vk::AccessFlagBits::eNone,
                .oldLayout = vk::ImageLayout::eColorAttachmentOptimal,
                .newLayout = vk::ImageLayout::ePresentSrcKHR,
                .srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                .dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                .image = swapchain_image,
                .subresourceRange{
                    .aspectMask = vk::ImageAspectFlagBits::eColor,
                    .baseMipLevel = 0,
                    .levelCount = 1,
                    .baseArrayLayer = 0,
                    .layerCount = VK_REMAINING_ARRAY_LAYERS,
                },
            };
            cmdbuf.pipelineBarrier(vk::PipelineStageFlagBits::eColorAttachmentOutput,
                                   vk::PipelineStageFlagBits::eBottomOfPipe,
                                   vk::DependencyFlagBits::eByRegion, {}, {}, libra_post_barrier);
        } else {
            const vk::ImageMemoryBarrier restore_src_barrier{
                .srcAccessMask = vk::AccessFlagBits::eShaderRead,
                .dstAccessMask = vk::AccessFlagBits::eTransferRead,
                .oldLayout = vk::ImageLayout::eShaderReadOnlyOptimal,
                .newLayout = vk::ImageLayout::eTransferSrcOptimal,
                .srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                .dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                .image = frame->image,
                .subresourceRange{
                    .aspectMask = vk::ImageAspectFlagBits::eColor,
                    .baseMipLevel = 0,
                    .levelCount = 1,
                    .baseArrayLayer = 0,
                    .layerCount = VK_REMAINING_ARRAY_LAYERS,
                },
            };
            cmdbuf.pipelineBarrier(vk::PipelineStageFlagBits::eFragmentShader,
                                   vk::PipelineStageFlagBits::eTransfer,
                                   vk::DependencyFlagBits::eByRegion, {}, {}, restore_src_barrier);
        }
    } else {
        librashader.ResetVulkan();
    }

    if (!libra_rendered) {
        const vk::Device device = instance.GetDevice();
        if (fg_fence_pending) {
            bool fg_ready = false;
            for (int attempt = 0; attempt < 20; ++attempt) {
                const vk::Result r = device.waitForFences(fg_fence, true, 50'000'000ULL);
                if (r == vk::Result::eSuccess) {
                    fg_ready = true;
                    break;
                }
                if ((r != vk::Result::eTimeout && r != vk::Result::eErrorInitializationFailed) ||
                    shutting_down.load()) {
                    fg_ready = (r != vk::Result::eTimeout && r != vk::Result::eErrorInitializationFailed);
                    break;
                }
            }
            if (fg_ready) {
                fg_fence_pending = false;
            }
        }

        vk::Image present_src_image = frame->image;
        u32 present_src_w = frame->width;
        u32 present_src_h = frame->height;

        const auto fsr_mode = use_libra ? Settings::FsrMode::Off : Settings::values.fsr_mode.GetValue();
        if (fsr_mode != Settings::FsrMode::Off) {
            if (!fsr_upscaler) {
                fsr_upscaler = std::make_unique<FsrUpscaler>(instance, swapchain.GetSurfaceFormat().format);
            }
            const vk::ImageMemoryBarrier fsr_in_barrier{
                .srcAccessMask = vk::AccessFlagBits::eColorAttachmentWrite | vk::AccessFlagBits::eShaderRead,
                .dstAccessMask = vk::AccessFlagBits::eShaderRead,
                .oldLayout = vk::ImageLayout::eTransferSrcOptimal,
                .newLayout = vk::ImageLayout::eShaderReadOnlyOptimal,
                .srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                .dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                .image = frame->image,
                .subresourceRange{
                    .aspectMask = vk::ImageAspectFlagBits::eColor,
                    .baseMipLevel = 0,
                    .levelCount = 1,
                    .baseArrayLayer = 0,
                    .layerCount = VK_REMAINING_ARRAY_LAYERS,
                },
            };
            cmdbuf.pipelineBarrier(vk::PipelineStageFlagBits::eColorAttachmentOutput |
                                       vk::PipelineStageFlagBits::eFragmentShader,
                                   vk::PipelineStageFlagBits::eFragmentShader,
                                   vk::DependencyFlagBits::eByRegion, {}, {}, fsr_in_barrier);

            const auto fsr_out = fsr_upscaler->Apply(
                cmdbuf, frame->image, frame->image_view, {frame->width, frame->height}, extent,
                fsr_mode, Settings::GetEffectiveFsrSharpness(), Settings::GetFsrTemporalWeight(),
                Settings::GetFsrRenderScale());
            if (fsr_out.image) {
                present_src_image = fsr_out.image;
                present_src_w = fsr_out.extent.width;
                present_src_h = fsr_out.extent.height;
            } else {
                const vk::ImageMemoryBarrier restore_barrier{
                    .srcAccessMask = vk::AccessFlagBits::eShaderRead,
                    .dstAccessMask = vk::AccessFlagBits::eTransferRead,
                    .oldLayout = vk::ImageLayout::eShaderReadOnlyOptimal,
                    .newLayout = vk::ImageLayout::eTransferSrcOptimal,
                    .srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                    .dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                    .image = frame->image,
                    .subresourceRange{
                        .aspectMask = vk::ImageAspectFlagBits::eColor,
                        .baseMipLevel = 0,
                        .levelCount = 1,
                        .baseArrayLayer = 0,
                        .layerCount = VK_REMAINING_ARRAY_LAYERS,
                    },
                };
                cmdbuf.pipelineBarrier(vk::PipelineStageFlagBits::eFragmentShader,
                                       vk::PipelineStageFlagBits::eTransfer,
                                       vk::DependencyFlagBits::eByRegion, {}, {}, restore_barrier);
            }
        } else if (fsr_upscaler) {
            fsr_upscaler->ResetHistory();
        }

        if (fg_cooldown_frames > 0) {
            --fg_cooldown_frames;
        }
        const bool fg_setting = !use_libra && Settings::values.frame_generation_enabled.GetValue() &&
                                blit_supported && !shutting_down.load() && !low_refresh_rate &&
                                !fg_fence_pending && swapchain.GetImageCount() >= 3u;
        const bool use_fg = fg_setting && (fg_cooldown_frames == 0);
        if (use_fg) {
            if (!fsr3_frame_gen) {
                fsr3_frame_gen = std::make_unique<Fsr3FrameGen>(instance);
            }
            const auto fg_cycle_start = std::chrono::steady_clock::now();
            auto half_pace = std::chrono::microseconds(8333);
            if (has_last_frame_time) {
                const auto elapsed = std::chrono::duration_cast<std::chrono::microseconds>(
                    fg_cycle_start - last_frame_time);
                const auto clamped_half = std::clamp<s64>(elapsed.count() / 2, 2000, 8333);
                half_pace = std::chrono::microseconds(clamped_half);
            }
            last_frame_time = fg_cycle_start;
            has_last_frame_time = true;

            if (fsr3_frame_gen->PrepareAndGenerate(cmdbuf, present_src_image,
                                                   {present_src_w, present_src_h})) {
                const vk::Image gen_img = fsr3_frame_gen->GetGeneratedImage();
                const vk::ImageMemoryBarrier fg_pre{
                    .srcAccessMask = vk::AccessFlagBits::eNone,
                    .dstAccessMask = vk::AccessFlagBits::eTransferWrite,
                    .oldLayout = vk::ImageLayout::eUndefined,
                    .newLayout = vk::ImageLayout::eTransferDstOptimal,
                    .srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                    .dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                    .image = swapchain_image,
                    .subresourceRange{
                        .aspectMask = vk::ImageAspectFlagBits::eColor,
                        .baseMipLevel = 0,
                        .levelCount = 1,
                        .baseArrayLayer = 0,
                        .layerCount = VK_REMAINING_ARRAY_LAYERS,
                    },
                };
                const vk::ImageMemoryBarrier fg_post{
                    .srcAccessMask = vk::AccessFlagBits::eTransferWrite,
                    .dstAccessMask = vk::AccessFlagBits::eNone,
                    .oldLayout = vk::ImageLayout::eTransferDstOptimal,
                    .newLayout = vk::ImageLayout::ePresentSrcKHR,
                    .srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                    .dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                    .image = swapchain_image,
                    .subresourceRange{
                        .aspectMask = vk::ImageAspectFlagBits::eColor,
                        .baseMipLevel = 0,
                        .levelCount = 1,
                        .baseArrayLayer = 0,
                        .layerCount = VK_REMAINING_ARRAY_LAYERS,
                    },
                };
                cmdbuf.pipelineBarrier(vk::PipelineStageFlagBits::eTopOfPipe,
                                       vk::PipelineStageFlagBits::eTransfer,
                                       vk::DependencyFlagBits::eByRegion, {}, {}, fg_pre);
                cmdbuf.blitImage(gen_img, vk::ImageLayout::eTransferSrcOptimal, swapchain_image,
                                 vk::ImageLayout::eTransferDstOptimal,
                                 MakeImageBlit(present_src_w, present_src_h, extent.width, extent.height),
                                 vk::Filter::eLinear);
                cmdbuf.pipelineBarrier(vk::PipelineStageFlagBits::eTransfer,
                                       vk::PipelineStageFlagBits::eBottomOfPipe,
                                       vk::DependencyFlagBits::eByRegion, {}, {}, fg_post);
                cmdbuf.end();

                static constexpr std::array<vk::PipelineStageFlags, 2> fg_wait_stages = {
                    vk::PipelineStageFlagBits::eTransfer |
                        vk::PipelineStageFlagBits::eColorAttachmentOutput,
                    vk::PipelineStageFlagBits::eAllGraphics |
                        vk::PipelineStageFlagBits::eComputeShader,
                };
                const std::array fg_wait_sems = {swapchain.GetImageAcquiredSemaphore(),
                                                 frame->render_ready};
                const std::array fg_sig_sems = {swapchain.GetPresentReadySemaphore(),
                                                fg_to_real_semaphore};
                const vk::SubmitInfo fg_submit{
                    .waitSemaphoreCount = static_cast<u32>(fg_wait_sems.size()),
                    .pWaitSemaphores = fg_wait_sems.data(),
                    .pWaitDstStageMask = fg_wait_stages.data(),
                    .commandBufferCount = 1u,
                    .pCommandBuffers = &cmdbuf,
                    .signalSemaphoreCount = static_cast<u32>(fg_sig_sems.size()),
                    .pSignalSemaphores = fg_sig_sems.data(),
                };
                device.resetFences(fg_fence);
                {
                    std::scoped_lock submit_lock{scheduler.submit_mutex, recreate_surface_mutex};
                    try {
                        graphics_queue.submit(fg_submit, fg_fence);
                    } catch (vk::DeviceLostError& err) {
                        LOG_CRITICAL(Render_Vulkan, "Device lost during FG present submit: {}",
                                     err.what());
                        UNREACHABLE();
                    }
                    fg_fence_pending = true;
                }
                swapchain.Present();

                if (!shutting_down.load()) {
                    std::this_thread::sleep_for(half_pace);
                }
                while (!swapchain.AcquireNextImage()) {
                    recreate_swapchain();
                    if (shutting_down.load() || !swapchain.GetHandle()) {
                        if (fg_fence_pending && fg_fence) {
                            for (int attempt = 0; attempt < 20; ++attempt) {
                                const vk::Result r =
                                    device.waitForFences(fg_fence, true, 50'000'000ULL);
                                if (r == vk::Result::eSuccess) {
                                    break;
                                }
                                if (r != vk::Result::eTimeout &&
                                    r != vk::Result::eErrorInitializationFailed) {
                                    break;
                                }
                            }
                            fg_fence_pending = false;
                        }
                        {
                            std::scoped_lock submit_lock{scheduler.submit_mutex,
                                                         recreate_surface_mutex};
                            try {
                                graphics_queue.waitIdle();
                            } catch (...) {
                            }
                        }
                        return;
                    }
                }
                const vk::Image swapchain_image2 = swapchain.Image();
                const vk::Extent2D extent2 = swapchain.GetExtent();
                const vk::CommandBuffer real_cmd = frame->fg_cmdbuf;
                real_cmd.reset({});
                real_cmd.begin(begin_info);
                const vk::ImageMemoryBarrier real_pre{
                    .srcAccessMask = vk::AccessFlagBits::eNone,
                    .dstAccessMask = vk::AccessFlagBits::eTransferWrite,
                    .oldLayout = vk::ImageLayout::eUndefined,
                    .newLayout = vk::ImageLayout::eTransferDstOptimal,
                    .srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                    .dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                    .image = swapchain_image2,
                    .subresourceRange{
                        .aspectMask = vk::ImageAspectFlagBits::eColor,
                        .baseMipLevel = 0,
                        .levelCount = 1,
                        .baseArrayLayer = 0,
                        .layerCount = VK_REMAINING_ARRAY_LAYERS,
                    },
                };
                const vk::ImageMemoryBarrier real_post{
                    .srcAccessMask = vk::AccessFlagBits::eTransferWrite,
                    .dstAccessMask = vk::AccessFlagBits::eNone,
                    .oldLayout = vk::ImageLayout::eTransferDstOptimal,
                    .newLayout = vk::ImageLayout::ePresentSrcKHR,
                    .srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                    .dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                    .image = swapchain_image2,
                    .subresourceRange{
                        .aspectMask = vk::ImageAspectFlagBits::eColor,
                        .baseMipLevel = 0,
                        .levelCount = 1,
                        .baseArrayLayer = 0,
                        .layerCount = VK_REMAINING_ARRAY_LAYERS,
                    },
                };
                real_cmd.pipelineBarrier(vk::PipelineStageFlagBits::eTopOfPipe,
                                         vk::PipelineStageFlagBits::eTransfer,
                                         vk::DependencyFlagBits::eByRegion, {}, {}, real_pre);
                real_cmd.blitImage(present_src_image, vk::ImageLayout::eTransferSrcOptimal,
                                   swapchain_image2, vk::ImageLayout::eTransferDstOptimal,
                                   MakeImageBlit(present_src_w, present_src_h, extent2.width,
                                                 extent2.height),
                                   Settings::values.filter_mode.GetValue() ? vk::Filter::eLinear
                                                                           : vk::Filter::eNearest);
                real_cmd.pipelineBarrier(vk::PipelineStageFlagBits::eTransfer,
                                         vk::PipelineStageFlagBits::eBottomOfPipe,
                                         vk::DependencyFlagBits::eByRegion, {}, {}, real_post);
                real_cmd.end();

                static constexpr std::array<vk::PipelineStageFlags, 2> real_wait_stages = {
                    vk::PipelineStageFlagBits::eTransfer,
                    vk::PipelineStageFlagBits::eTransfer,
                };
                const vk::Semaphore present_ready2 = swapchain.GetPresentReadySemaphore();
                const std::array real_wait_sems = {swapchain.GetImageAcquiredSemaphore(),
                                                   fg_to_real_semaphore};
                const vk::SubmitInfo real_submit{
                    .waitSemaphoreCount = static_cast<u32>(real_wait_sems.size()),
                    .pWaitSemaphores = real_wait_sems.data(),
                    .pWaitDstStageMask = real_wait_stages.data(),
                    .commandBufferCount = 1u,
                    .pCommandBuffers = &real_cmd,
                    .signalSemaphoreCount = 1u,
                    .pSignalSemaphores = &present_ready2,
                };
                {
                    std::scoped_lock submit_lock{scheduler.submit_mutex, recreate_surface_mutex};
                    try {
                        graphics_queue.submit(real_submit, frame->present_done);
                    } catch (vk::DeviceLostError& err) {
                        LOG_CRITICAL(Render_Vulkan, "Device lost during real present submit: {}",
                                     err.what());
                        UNREACHABLE();
                    }
                }
                swapchain.Present();

                const auto cycle_us = std::chrono::duration_cast<std::chrono::microseconds>(
                    std::chrono::steady_clock::now() - fg_cycle_start);
                if (swapchain.GetPresentMode() == vk::PresentModeKHR::eFifo &&
                    cycle_us.count() > 25'000) {
                    if (++fg_fifo_slow_streak >= 3u) {
                        fg_cooldown_frames = 60u;
                        fg_fifo_slow_streak = 0u;
                    }
                } else {
                    fg_fifo_slow_streak = 0u;
                }
                return;
            }
        } else {
            if (fsr3_frame_gen && !fg_setting) {
                fsr3_frame_gen->Reset();
            }
            if (!fg_setting) {
                has_last_frame_time = false;
                fg_fifo_slow_streak = 0u;
            }
        }

        const std::array pre_barriers{
            vk::ImageMemoryBarrier{
                .srcAccessMask = vk::AccessFlagBits::eNone,
                .dstAccessMask = vk::AccessFlagBits::eTransferWrite,
                .oldLayout = vk::ImageLayout::eUndefined,
                .newLayout = vk::ImageLayout::eTransferDstOptimal,
                .srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                .dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                .image = swapchain_image,
                .subresourceRange{
                    .aspectMask = vk::ImageAspectFlagBits::eColor,
                    .baseMipLevel = 0,
                    .levelCount = 1,
                    .baseArrayLayer = 0,
                    .layerCount = VK_REMAINING_ARRAY_LAYERS,
                },
            },
            vk::ImageMemoryBarrier{
                .srcAccessMask = vk::AccessFlagBits::eColorAttachmentWrite,
                .dstAccessMask = vk::AccessFlagBits::eTransferRead,
                .oldLayout = vk::ImageLayout::eTransferSrcOptimal,
                .newLayout = vk::ImageLayout::eTransferSrcOptimal,
                .srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                .dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                .image = present_src_image,
                .subresourceRange{
                    .aspectMask = vk::ImageAspectFlagBits::eColor,
                    .baseMipLevel = 0,
                    .levelCount = 1,
                    .baseArrayLayer = 0,
                    .layerCount = VK_REMAINING_ARRAY_LAYERS,
                },
            },
        };
        const vk::ImageMemoryBarrier post_barrier{
            .srcAccessMask = vk::AccessFlagBits::eTransferWrite,
            .dstAccessMask = vk::AccessFlagBits::eNone,
            .oldLayout = vk::ImageLayout::eTransferDstOptimal,
            .newLayout = vk::ImageLayout::ePresentSrcKHR,
            .srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
            .dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
            .image = swapchain_image,
            .subresourceRange{
                .aspectMask = vk::ImageAspectFlagBits::eColor,
                .baseMipLevel = 0,
                .levelCount = 1,
                .baseArrayLayer = 0,
                .layerCount = VK_REMAINING_ARRAY_LAYERS,
            },
        };

        cmdbuf.pipelineBarrier(vk::PipelineStageFlagBits::eColorAttachmentOutput |
                                   vk::PipelineStageFlagBits::eTransfer,
                               vk::PipelineStageFlagBits::eTransfer,
                               vk::DependencyFlagBits::eByRegion, {}, {}, pre_barriers);

        if (blit_supported) {
            cmdbuf.blitImage(present_src_image, vk::ImageLayout::eTransferSrcOptimal,
                             swapchain_image, vk::ImageLayout::eTransferDstOptimal,
                             MakeImageBlit(present_src_w, present_src_h, extent.width, extent.height),
                             Settings::values.filter_mode.GetValue() ? vk::Filter::eLinear
                                                                     : vk::Filter::eNearest);
        } else {
            cmdbuf.copyImage(present_src_image, vk::ImageLayout::eTransferSrcOptimal,
                             swapchain_image, vk::ImageLayout::eTransferDstOptimal,
                             MakeImageCopy(present_src_w, present_src_h, extent.width, extent.height));
        }

        cmdbuf.pipelineBarrier(vk::PipelineStageFlagBits::eTransfer,
                               vk::PipelineStageFlagBits::eBottomOfPipe,
                               vk::DependencyFlagBits::eByRegion, {}, {}, post_barrier);
    }

    cmdbuf.end();

    static constexpr std::array<vk::PipelineStageFlags, 2> wait_stage_masks = {
        vk::PipelineStageFlagBits::eColorAttachmentOutput | vk::PipelineStageFlagBits::eTransfer,
        vk::PipelineStageFlagBits::eAllGraphics,
    };

    const vk::Semaphore present_ready = swapchain.GetPresentReadySemaphore();
    const vk::Semaphore image_acquired = swapchain.GetImageAcquiredSemaphore();
    const std::array wait_semaphores = {image_acquired, frame->render_ready};

    vk::SubmitInfo submit_info = {
        .waitSemaphoreCount = static_cast<u32>(wait_semaphores.size()),
        .pWaitSemaphores = wait_semaphores.data(),
        .pWaitDstStageMask = wait_stage_masks.data(),
        .commandBufferCount = 1u,
        .pCommandBuffers = &cmdbuf,
        .signalSemaphoreCount = 1,
        .pSignalSemaphores = &present_ready,
    };

    std::scoped_lock submit_lock{scheduler.submit_mutex, recreate_surface_mutex};

    try {
        graphics_queue.submit(submit_info, frame->present_done);
    } catch (vk::DeviceLostError& err) {
        LOG_CRITICAL(Render_Vulkan, "Device lost during present submit: {}", err.what());
        UNREACHABLE();
    }

    swapchain.Present();
}

vk::RenderPass PresentWindow::CreateRenderpass() {
    const vk::AttachmentReference color_ref = {
        .attachment = 0,
        .layout = vk::ImageLayout::eGeneral,
    };

    const vk::SubpassDescription subpass = {
        .pipelineBindPoint = vk::PipelineBindPoint::eGraphics,
        .inputAttachmentCount = 0,
        .pInputAttachments = nullptr,
        .colorAttachmentCount = 1u,
        .pColorAttachments = &color_ref,
        .pResolveAttachments = 0,
        .pDepthStencilAttachment = nullptr,
    };

    const vk::AttachmentDescription color_attachment = {
        .format = swapchain.GetSurfaceFormat().format,
        .loadOp = vk::AttachmentLoadOp::eClear,
        .storeOp = vk::AttachmentStoreOp::eStore,
        .stencilLoadOp = vk::AttachmentLoadOp::eDontCare,
        .stencilStoreOp = vk::AttachmentStoreOp::eDontCare,
        .initialLayout = vk::ImageLayout::eUndefined,
        .finalLayout = vk::ImageLayout::eTransferSrcOptimal,
    };

    const vk::RenderPassCreateInfo renderpass_info = {
        .attachmentCount = 1,
        .pAttachments = &color_attachment,
        .subpassCount = 1,
        .pSubpasses = &subpass,
        .dependencyCount = 0,
        .pDependencies = nullptr,
    };

    return instance.GetDevice().createRenderPass(renderpass_info);
}

} // namespace Vulkan
