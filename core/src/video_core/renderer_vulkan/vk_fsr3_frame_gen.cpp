// Copyright 2026 STORM 3DS Project
// Licensed under GPLv3 or any later version

#include <algorithm>
#include <array>
#include "video_core/renderer_vulkan/vk_fsr3_frame_gen.h"
#include <vk_mem_alloc.h>
#include "common/logging/log.h"
#include "video_core/host_shaders/vulkan_fsr3_frame_interpolation_comp.h"
#include "video_core/host_shaders/vulkan_fsr3_optical_flow_comp.h"
#include "video_core/renderer_vulkan/vk_instance.h"
#include "video_core/renderer_vulkan/vk_shader_util.h"

namespace Vulkan {

namespace {

struct FlowPushConstants {
    float inv_w;
    float inv_h;
    float w;
    float h;
    float search_radius;
    float block_size;
};

struct InterpPushConstants {
    float inv_w;
    float inv_h;
    float w;
    float h;
    float blend_factor;
    float flow_scale;
};

vk::ImageMemoryBarrier MakeBarrier(vk::Image image, vk::AccessFlags src_access,
                                   vk::AccessFlags dst_access, vk::ImageLayout old_layout,
                                   vk::ImageLayout new_layout) {
    return vk::ImageMemoryBarrier{
        .srcAccessMask = src_access,
        .dstAccessMask = dst_access,
        .oldLayout = old_layout,
        .newLayout = new_layout,
        .srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
        .dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
        .image = image,
        .subresourceRange{vk::ImageAspectFlagBits::eColor, 0, 1, 0, 1},
    };
}

} // namespace

Fsr3FrameGen::Fsr3FrameGen(const Instance& instance_) : instance{instance_} {}

Fsr3FrameGen::~Fsr3FrameGen() {
    DestroyImages();
    DestroyStaticResources();
}

void Fsr3FrameGen::Reset() {
    has_history = false;
}

void Fsr3FrameGen::DestroyStaticResources() {
    const vk::Device device = instance.GetDevice();
    if (flow_pipeline) {
        device.destroyPipeline(flow_pipeline);
        flow_pipeline = nullptr;
    }
    if (interp_pipeline) {
        device.destroyPipeline(interp_pipeline);
        interp_pipeline = nullptr;
    }
    if (flow_pipe_layout) {
        device.destroyPipelineLayout(flow_pipe_layout);
        flow_pipe_layout = nullptr;
    }
    if (interp_pipe_layout) {
        device.destroyPipelineLayout(interp_pipe_layout);
        interp_pipe_layout = nullptr;
    }
    if (descriptor_pool) {
        device.destroyDescriptorPool(descriptor_pool);
        descriptor_pool = nullptr;
    }
    if (flow_dsl) {
        device.destroyDescriptorSetLayout(flow_dsl);
        flow_dsl = nullptr;
    }
    if (interp_dsl) {
        device.destroyDescriptorSetLayout(interp_dsl);
        interp_dsl = nullptr;
    }
    if (linear_sampler) {
        device.destroySampler(linear_sampler);
        linear_sampler = nullptr;
    }
    resources_ready = false;
}

void Fsr3FrameGen::DestroyImages() {
    const vk::Device device = instance.GetDevice();
    const VmaAllocator allocator = instance.GetAllocator();
    auto destroy_img = [&](ComputeImage& img) {
        if (img.view) {
            device.destroyImageView(img.view);
            img.view = nullptr;
        }
        if (img.image) {
            vmaDestroyImage(allocator, img.image, img.allocation);
            img.image = nullptr;
            img.allocation = nullptr;
        }
        img.initialized = false;
    };
    destroy_img(curr_frame);
    destroy_img(prev_frame);
    destroy_img(motion_vectors);
    destroy_img(interp_frame);
    target_extent = vk::Extent2D{0, 0};
    has_history = false;
}

bool Fsr3FrameGen::EnsurePipelines() {
    if (resources_ready) {
        return true;
    }
    if (resources_failed) {
        return false;
    }
    const vk::Device device = instance.GetDevice();
    vk::ShaderModule flow_mod{};
    vk::ShaderModule interp_mod{};
    const auto cleanup_mods = [&] {
        if (flow_mod) device.destroyShaderModule(flow_mod);
        if (interp_mod) device.destroyShaderModule(interp_mod);
    };

    try {
        flow_mod = Compile(HostShaders::VULKAN_FSR3_OPTICAL_FLOW_COMP,
                           vk::ShaderStageFlagBits::eCompute, device);
        interp_mod = Compile(HostShaders::VULKAN_FSR3_FRAME_INTERPOLATION_COMP,
                             vk::ShaderStageFlagBits::eCompute, device);
        if (!flow_mod || !interp_mod) {
            cleanup_mods();
            resources_failed = true;
            LOG_ERROR(Render_Vulkan, "Failed compiling FSR 3 Frame Generation compute shaders");
            return false;
        }

        linear_sampler = device.createSampler(vk::SamplerCreateInfo{
            .magFilter = vk::Filter::eLinear,
            .minFilter = vk::Filter::eLinear,
            .mipmapMode = vk::SamplerMipmapMode::eNearest,
            .addressModeU = vk::SamplerAddressMode::eClampToEdge,
            .addressModeV = vk::SamplerAddressMode::eClampToEdge,
            .addressModeW = vk::SamplerAddressMode::eClampToEdge,
            .maxLod = 1.0f,
        });

        const std::array<vk::DescriptorSetLayoutBinding, 3> flow_bindings{{
            {0, vk::DescriptorType::eCombinedImageSampler, 1, vk::ShaderStageFlagBits::eCompute},
            {1, vk::DescriptorType::eCombinedImageSampler, 1, vk::ShaderStageFlagBits::eCompute},
            {2, vk::DescriptorType::eStorageImage, 1, vk::ShaderStageFlagBits::eCompute},
        }};
        flow_dsl = device.createDescriptorSetLayout(vk::DescriptorSetLayoutCreateInfo{
            .bindingCount = static_cast<u32>(flow_bindings.size()),
            .pBindings = flow_bindings.data(),
        });

        const std::array<vk::DescriptorSetLayoutBinding, 4> interp_bindings{{
            {0, vk::DescriptorType::eCombinedImageSampler, 1, vk::ShaderStageFlagBits::eCompute},
            {1, vk::DescriptorType::eCombinedImageSampler, 1, vk::ShaderStageFlagBits::eCompute},
            {2, vk::DescriptorType::eCombinedImageSampler, 1, vk::ShaderStageFlagBits::eCompute},
            {3, vk::DescriptorType::eStorageImage, 1, vk::ShaderStageFlagBits::eCompute},
        }};
        interp_dsl = device.createDescriptorSetLayout(vk::DescriptorSetLayoutCreateInfo{
            .bindingCount = static_cast<u32>(interp_bindings.size()),
            .pBindings = interp_bindings.data(),
        });

        const std::array<vk::DescriptorPoolSize, 2> pool_sizes{{
            {vk::DescriptorType::eCombinedImageSampler, 8},
            {vk::DescriptorType::eStorageImage, 4},
        }};
        descriptor_pool = device.createDescriptorPool(vk::DescriptorPoolCreateInfo{
            .maxSets = 4,
            .poolSizeCount = static_cast<u32>(pool_sizes.size()),
            .pPoolSizes = pool_sizes.data(),
        });

        const std::array<vk::DescriptorSetLayout, 2> alloc_dsl{flow_dsl, interp_dsl};
        auto sets = device.allocateDescriptorSets(vk::DescriptorSetAllocateInfo{
            .descriptorPool = descriptor_pool,
            .descriptorSetCount = 2,
            .pSetLayouts = alloc_dsl.data(),
        });
        flow_desc_set = sets[0];
        interp_desc_set = sets[1];

        const vk::PushConstantRange flow_pc{vk::ShaderStageFlagBits::eCompute, 0,
                                            sizeof(FlowPushConstants)};
        flow_pipe_layout = device.createPipelineLayout(vk::PipelineLayoutCreateInfo{
            .setLayoutCount = 1,
            .pSetLayouts = &flow_dsl,
            .pushConstantRangeCount = 1,
            .pPushConstantRanges = &flow_pc,
        });

        const vk::PushConstantRange interp_pc{vk::ShaderStageFlagBits::eCompute, 0,
                                              sizeof(InterpPushConstants)};
        interp_pipe_layout = device.createPipelineLayout(vk::PipelineLayoutCreateInfo{
            .setLayoutCount = 1,
            .pSetLayouts = &interp_dsl,
            .pushConstantRangeCount = 1,
            .pPushConstantRanges = &interp_pc,
        });

        flow_pipeline = device.createComputePipeline({}, vk::ComputePipelineCreateInfo{
            .stage = {.stage = vk::ShaderStageFlagBits::eCompute, .module = flow_mod, .pName = "main"},
            .layout = flow_pipe_layout,
        }).value;

        interp_pipeline = device.createComputePipeline({}, vk::ComputePipelineCreateInfo{
            .stage = {.stage = vk::ShaderStageFlagBits::eCompute, .module = interp_mod, .pName = "main"},
            .layout = interp_pipe_layout,
        }).value;

        cleanup_mods();
        resources_ready = true;
        return true;
    } catch (const vk::SystemError& err) {
        cleanup_mods();
        DestroyStaticResources();
        resources_failed = true;
        LOG_ERROR(Render_Vulkan, "Failed initializing FSR 3 FrameGen compute pipeline: {}",
                  err.what());
        return false;
    }
}

void Fsr3FrameGen::EnsureImages(vk::Extent2D extent) {
    if (target_extent == extent && curr_frame.image && interp_frame.image) {
        return;
    }
    try {
        instance.GetDevice().waitIdle();
    } catch (...) {
    }
    DestroyImages();
    target_extent = extent;
    flow_extent = vk::Extent2D{
        std::max(1u, (extent.width + 3u) / 4u),
        std::max(1u, (extent.height + 3u) / 4u),
    };

    const vk::FormatProperties mv_props =
        instance.GetPhysicalDevice().getFormatProperties(vk::Format::eR16G16Sfloat);
    if (!(mv_props.optimalTilingFeatures & vk::FormatFeatureFlagBits::eStorageImage)) {
        LOG_WARNING(Render_Vulkan,
                    "FSR 3 FrameGen disabled: eR16G16Sfloat lacks optimal storage image support");
        resources_failed = true;
        return;
    }

    const vk::Device device = instance.GetDevice();
    const VmaAllocator allocator = instance.GetAllocator();

    auto create_img = [&](ComputeImage& out, vk::Extent2D ext, vk::Format fmt,
                          vk::ImageUsageFlags usage) {
        const vk::ImageCreateInfo info{
            .imageType = vk::ImageType::e2D,
            .format = fmt,
            .extent = {ext.width, ext.height, 1},
            .mipLevels = 1,
            .arrayLayers = 1,
            .samples = vk::SampleCountFlagBits::e1,
            .tiling = vk::ImageTiling::eOptimal,
            .usage = usage,
            .initialLayout = vk::ImageLayout::eUndefined,
        };
        const VmaAllocationCreateInfo alloc_info{
            .flags = VMA_ALLOCATION_CREATE_WITHIN_BUDGET_BIT,
            .usage = VMA_MEMORY_USAGE_AUTO_PREFER_DEVICE,
        };
        VkImage unsafe_img{};
        const VkImageCreateInfo raw = static_cast<VkImageCreateInfo>(info);
        if (vmaCreateImage(allocator, &raw, &alloc_info, &unsafe_img, &out.allocation, nullptr) !=
            VK_SUCCESS) {
            return false;
        }
        out.image = vk::Image{unsafe_img};
        out.view = device.createImageView(vk::ImageViewCreateInfo{
            .image = out.image,
            .viewType = vk::ImageViewType::e2D,
            .format = fmt,
            .subresourceRange{vk::ImageAspectFlagBits::eColor, 0, 1, 0, 1},
        });
        out.initialized = false;
        return true;
    };

    const vk::ImageUsageFlags color_usage = vk::ImageUsageFlagBits::eSampled |
                                            vk::ImageUsageFlagBits::eTransferSrc |
                                            vk::ImageUsageFlagBits::eTransferDst;
    const vk::ImageUsageFlags storage_usage = vk::ImageUsageFlagBits::eStorage |
                                              vk::ImageUsageFlagBits::eSampled |
                                              vk::ImageUsageFlagBits::eTransferSrc;

    if (!create_img(curr_frame, extent, vk::Format::eR8G8B8A8Unorm, color_usage) ||
        !create_img(prev_frame, extent, vk::Format::eR8G8B8A8Unorm, color_usage) ||
        !create_img(motion_vectors, flow_extent, vk::Format::eR16G16Sfloat, storage_usage) ||
        !create_img(interp_frame, extent, vk::Format::eR8G8B8A8Unorm, storage_usage)) {
        DestroyImages();
        resources_failed = true;
        return;
    }

    const vk::DescriptorImageInfo curr_info{
        linear_sampler, curr_frame.view, vk::ImageLayout::eShaderReadOnlyOptimal};
    const vk::DescriptorImageInfo prev_info{
        linear_sampler, prev_frame.view, vk::ImageLayout::eShaderReadOnlyOptimal};
    const vk::DescriptorImageInfo mv_store_info{
        {}, motion_vectors.view, vk::ImageLayout::eGeneral};
    const vk::DescriptorImageInfo mv_read_info{
        linear_sampler, motion_vectors.view, vk::ImageLayout::eShaderReadOnlyOptimal};
    const vk::DescriptorImageInfo interp_store_info{
        {}, interp_frame.view, vk::ImageLayout::eGeneral};

    const std::array<vk::WriteDescriptorSet, 7> writes{{
        {.dstSet = flow_desc_set, .dstBinding = 0, .descriptorCount = 1,
         .descriptorType = vk::DescriptorType::eCombinedImageSampler, .pImageInfo = &curr_info},
        {.dstSet = flow_desc_set, .dstBinding = 1, .descriptorCount = 1,
         .descriptorType = vk::DescriptorType::eCombinedImageSampler, .pImageInfo = &prev_info},
        {.dstSet = flow_desc_set, .dstBinding = 2, .descriptorCount = 1,
         .descriptorType = vk::DescriptorType::eStorageImage, .pImageInfo = &mv_store_info},
        {.dstSet = interp_desc_set, .dstBinding = 0, .descriptorCount = 1,
         .descriptorType = vk::DescriptorType::eCombinedImageSampler, .pImageInfo = &curr_info},
        {.dstSet = interp_desc_set, .dstBinding = 1, .descriptorCount = 1,
         .descriptorType = vk::DescriptorType::eCombinedImageSampler, .pImageInfo = &prev_info},
        {.dstSet = interp_desc_set, .dstBinding = 2, .descriptorCount = 1,
         .descriptorType = vk::DescriptorType::eCombinedImageSampler, .pImageInfo = &mv_read_info},
        {.dstSet = interp_desc_set, .dstBinding = 3, .descriptorCount = 1,
         .descriptorType = vk::DescriptorType::eStorageImage, .pImageInfo = &interp_store_info},
    }};
    device.updateDescriptorSets(writes, {});
}

bool Fsr3FrameGen::PrepareAndGenerate(vk::CommandBuffer cmdbuf, vk::Image current_src,
                                      vk::Extent2D extent) {
    if (extent.width == 0 || extent.height == 0) {
        return false;
    }
    if (!EnsurePipelines()) {
        return false;
    }
    EnsureImages(extent);
    if (!curr_frame.image || !interp_frame.image) {
        return false;
    }

    const vk::ImageCopy copy_region{
        .srcSubresource = {vk::ImageAspectFlagBits::eColor, 0, 0, 1},
        .dstSubresource = {vk::ImageAspectFlagBits::eColor, 0, 0, 1},
        .extent = {extent.width, extent.height, 1},
    };
    const vk::ImageBlit blit_region{
        .srcSubresource = {vk::ImageAspectFlagBits::eColor, 0, 0, 1},
        .srcOffsets = std::array{vk::Offset3D{0, 0, 0},
                                 vk::Offset3D{static_cast<s32>(extent.width),
                                              static_cast<s32>(extent.height), 1}},
        .dstSubresource = {vk::ImageAspectFlagBits::eColor, 0, 0, 1},
        .dstOffsets = std::array{vk::Offset3D{0, 0, 0},
                                 vk::Offset3D{static_cast<s32>(extent.width),
                                              static_cast<s32>(extent.height), 1}},
    };

    if (!has_history) {
        // Warmup frame: blit current_src (handles BGRA->RGBA swizzle) into curr_frame and prev_frame
        const std::array<vk::ImageMemoryBarrier, 2> pre_barriers{{
            MakeBarrier(curr_frame.image, vk::AccessFlagBits::eNone,
                        vk::AccessFlagBits::eTransferWrite, vk::ImageLayout::eUndefined,
                        vk::ImageLayout::eTransferDstOptimal),
            MakeBarrier(prev_frame.image, vk::AccessFlagBits::eNone,
                        vk::AccessFlagBits::eTransferWrite, vk::ImageLayout::eUndefined,
                        vk::ImageLayout::eTransferDstOptimal),
        }};
        cmdbuf.pipelineBarrier(vk::PipelineStageFlagBits::eTopOfPipe,
                               vk::PipelineStageFlagBits::eTransfer, {}, {}, {}, pre_barriers);

        cmdbuf.blitImage(current_src, vk::ImageLayout::eTransferSrcOptimal, curr_frame.image,
                         vk::ImageLayout::eTransferDstOptimal, 1, &blit_region,
                         vk::Filter::eNearest);
        cmdbuf.blitImage(current_src, vk::ImageLayout::eTransferSrcOptimal, prev_frame.image,
                         vk::ImageLayout::eTransferDstOptimal, 1, &blit_region,
                         vk::Filter::eNearest);

        const std::array<vk::ImageMemoryBarrier, 2> post_barriers{{
            MakeBarrier(curr_frame.image, vk::AccessFlagBits::eTransferWrite,
                        vk::AccessFlagBits::eShaderRead, vk::ImageLayout::eTransferDstOptimal,
                        vk::ImageLayout::eShaderReadOnlyOptimal),
            MakeBarrier(prev_frame.image, vk::AccessFlagBits::eTransferWrite,
                        vk::AccessFlagBits::eShaderRead, vk::ImageLayout::eTransferDstOptimal,
                        vk::ImageLayout::eShaderReadOnlyOptimal),
        }};
        cmdbuf.pipelineBarrier(vk::PipelineStageFlagBits::eTransfer,
                               vk::PipelineStageFlagBits::eComputeShader, {}, {}, {}, post_barriers);
        curr_frame.initialized = true;
        prev_frame.initialized = true;
        has_history = true;
        return false;
    }

    // 1. Copy previous curr_frame -> prev_frame (both R8G8B8A8Unorm)
    const std::array<vk::ImageMemoryBarrier, 2> copy1_pre{{
        MakeBarrier(curr_frame.image, vk::AccessFlagBits::eShaderRead,
                    vk::AccessFlagBits::eTransferRead, vk::ImageLayout::eShaderReadOnlyOptimal,
                    vk::ImageLayout::eTransferSrcOptimal),
        MakeBarrier(prev_frame.image, vk::AccessFlagBits::eShaderRead,
                    vk::AccessFlagBits::eTransferWrite, vk::ImageLayout::eShaderReadOnlyOptimal,
                    vk::ImageLayout::eTransferDstOptimal),
    }};
    cmdbuf.pipelineBarrier(vk::PipelineStageFlagBits::eComputeShader,
                           vk::PipelineStageFlagBits::eTransfer, {}, {}, {}, copy1_pre);
    cmdbuf.copyImage(curr_frame.image, vk::ImageLayout::eTransferSrcOptimal, prev_frame.image,
                     vk::ImageLayout::eTransferDstOptimal, 1, &copy_region);

    // 2. Blit current_src -> curr_frame (converts swapchain BGRA/RGBA cleanly)
    const vk::ImageMemoryBarrier copy2_pre = MakeBarrier(
        curr_frame.image, vk::AccessFlagBits::eTransferRead, vk::AccessFlagBits::eTransferWrite,
        vk::ImageLayout::eTransferSrcOptimal, vk::ImageLayout::eTransferDstOptimal);
    cmdbuf.pipelineBarrier(vk::PipelineStageFlagBits::eTransfer,
                           vk::PipelineStageFlagBits::eTransfer, {}, {}, {}, copy2_pre);
    cmdbuf.blitImage(current_src, vk::ImageLayout::eTransferSrcOptimal, curr_frame.image,
                     vk::ImageLayout::eTransferDstOptimal, 1, &blit_region,
                     vk::Filter::eNearest);

    // 3. Transition curr_frame & prev_frame -> ShaderReadOnly, motion_vectors -> General
    const std::array<vk::ImageMemoryBarrier, 3> flow_pre{{
        MakeBarrier(curr_frame.image, vk::AccessFlagBits::eTransferWrite,
                    vk::AccessFlagBits::eShaderRead, vk::ImageLayout::eTransferDstOptimal,
                    vk::ImageLayout::eShaderReadOnlyOptimal),
        MakeBarrier(prev_frame.image, vk::AccessFlagBits::eTransferWrite,
                    vk::AccessFlagBits::eShaderRead, vk::ImageLayout::eTransferDstOptimal,
                    vk::ImageLayout::eShaderReadOnlyOptimal),
        MakeBarrier(motion_vectors.image, vk::AccessFlagBits::eNone,
                    vk::AccessFlagBits::eShaderWrite,
                    motion_vectors.initialized ? vk::ImageLayout::eShaderReadOnlyOptimal
                                               : vk::ImageLayout::eUndefined,
                    vk::ImageLayout::eGeneral),
    }};
    cmdbuf.pipelineBarrier(vk::PipelineStageFlagBits::eTransfer,
                           vk::PipelineStageFlagBits::eComputeShader, {}, {}, {}, flow_pre);

    const FlowPushConstants flow_pc{
        .inv_w = 1.0f / static_cast<float>(flow_extent.width),
        .inv_h = 1.0f / static_cast<float>(flow_extent.height),
        .w = static_cast<float>(flow_extent.width),
        .h = static_cast<float>(flow_extent.height),
        .search_radius = 2.0f,
        .block_size = 4.0f,
    };
    cmdbuf.bindPipeline(vk::PipelineBindPoint::eCompute, flow_pipeline);
    cmdbuf.bindDescriptorSets(vk::PipelineBindPoint::eCompute, flow_pipe_layout, 0, 1,
                              &flow_desc_set, 0, nullptr);
    cmdbuf.pushConstants(flow_pipe_layout, vk::ShaderStageFlagBits::eCompute, 0,
                         sizeof(FlowPushConstants), &flow_pc);
    cmdbuf.dispatch((flow_extent.width + 15u) / 16u, (flow_extent.height + 15u) / 16u, 1u);
    motion_vectors.initialized = true;

    // 4. Transition motion_vectors -> ShaderReadOnly, interp_frame -> General
    const std::array<vk::ImageMemoryBarrier, 2> interp_pre{{
        MakeBarrier(motion_vectors.image, vk::AccessFlagBits::eShaderWrite,
                    vk::AccessFlagBits::eShaderRead, vk::ImageLayout::eGeneral,
                    vk::ImageLayout::eShaderReadOnlyOptimal),
        MakeBarrier(interp_frame.image,
                    interp_frame.initialized ? vk::AccessFlagBits::eTransferRead
                                             : vk::AccessFlagBits::eNone,
                    vk::AccessFlagBits::eShaderWrite,
                    interp_frame.initialized ? vk::ImageLayout::eTransferSrcOptimal
                                             : vk::ImageLayout::eUndefined,
                    vk::ImageLayout::eGeneral),
    }};
    cmdbuf.pipelineBarrier(vk::PipelineStageFlagBits::eComputeShader |
                               vk::PipelineStageFlagBits::eTransfer,
                           vk::PipelineStageFlagBits::eComputeShader, {}, {}, {}, interp_pre);

    const InterpPushConstants interp_pc{
        .inv_w = 1.0f / static_cast<float>(extent.width),
        .inv_h = 1.0f / static_cast<float>(extent.height),
        .w = static_cast<float>(extent.width),
        .h = static_cast<float>(extent.height),
        .blend_factor = 0.5f,
        .flow_scale = 4.0f,
    };
    cmdbuf.bindPipeline(vk::PipelineBindPoint::eCompute, interp_pipeline);
    cmdbuf.bindDescriptorSets(vk::PipelineBindPoint::eCompute, interp_pipe_layout, 0, 1,
                              &interp_desc_set, 0, nullptr);
    cmdbuf.pushConstants(interp_pipe_layout, vk::ShaderStageFlagBits::eCompute, 0,
                         sizeof(InterpPushConstants), &interp_pc);
    cmdbuf.dispatch((extent.width + 15u) / 16u, (extent.height + 15u) / 16u, 1u);
    interp_frame.initialized = true;

    // 5. Transition interp_frame -> TransferSrcOptimal for immediate swapchain blit
    const vk::ImageMemoryBarrier interp_post = MakeBarrier(
        interp_frame.image, vk::AccessFlagBits::eShaderWrite, vk::AccessFlagBits::eTransferRead,
        vk::ImageLayout::eGeneral, vk::ImageLayout::eTransferSrcOptimal);
    cmdbuf.pipelineBarrier(vk::PipelineStageFlagBits::eComputeShader,
                           vk::PipelineStageFlagBits::eTransfer, {}, {}, {}, interp_post);
    return true;
}

} // namespace Vulkan
