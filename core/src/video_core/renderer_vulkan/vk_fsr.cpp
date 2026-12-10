// Copyright 2026 STORM 3DS Project
// Licensed under GPLv3 or any later version

#include <algorithm>
#include <array>
#include <bit>
#include <cmath>
#include "video_core/renderer_vulkan/vk_fsr.h"
#include <vk_mem_alloc.h>
#include "common/logging/log.h"
#include "video_core/host_shaders/vulkan_fsr3_temporal_frag.h"
#include "video_core/host_shaders/vulkan_fsr_easu_frag.h"
#include "video_core/host_shaders/vulkan_fsr_fullscreen_vert.h"
#include "video_core/host_shaders/vulkan_fsr_rcas_frag.h"
#include "video_core/renderer_vulkan/vk_instance.h"
#include "video_core/renderer_vulkan/vk_shader_util.h"

namespace Vulkan {

namespace {

struct EasuPushConstants {
    std::array<u32, 4> con0;
    std::array<u32, 4> con1;
    std::array<u32, 4> con2;
    std::array<u32, 4> con3;
};

struct TemporalPushConstants {
    float blend_weight;
    float has_history;
    float inv_width;
    float inv_height;
};

struct RcasPushConstants {
    std::array<u32, 4> con0;
};

void FillFsrEasuCon(EasuPushConstants& pc, float in_w, float in_h, float out_w, float out_h) {
    pc.con0 = {
        std::bit_cast<u32>(in_w / out_w),
        std::bit_cast<u32>(in_h / out_h),
        std::bit_cast<u32>(0.5f * in_w / out_w - 0.5f),
        std::bit_cast<u32>(0.5f * in_h / out_h - 0.5f),
    };
    pc.con1 = {
        std::bit_cast<u32>(1.0f / in_w),
        std::bit_cast<u32>(1.0f / in_h),
        std::bit_cast<u32>(1.0f / in_w),
        std::bit_cast<u32>(-1.0f / in_h),
    };
    pc.con2 = {
        std::bit_cast<u32>(-1.0f / in_w),
        std::bit_cast<u32>(2.0f / in_h),
        std::bit_cast<u32>(1.0f / in_w),
        std::bit_cast<u32>(2.0f / in_h),
    };
    pc.con3 = {
        std::bit_cast<u32>(0.0f / in_w),
        std::bit_cast<u32>(4.0f / in_h),
        0u,
        0u,
    };
}

void FillFsrRcasCon(RcasPushConstants& pc, u32 sharpness_pct) {
    const float clamped = static_cast<float>(std::clamp(sharpness_pct, 0u, 100u)) / 100.0f;
    // Map 0..100% slider cleanly to FidelityFX stops (2.0 = soft .. 0.0 = max sharp)
    const float stops = (1.0f - clamped) * 2.0f;
    const float linear = std::exp2f(-stops);
    pc.con0 = {std::bit_cast<u32>(linear), 0u, 0u, 0u};
}

vk::ImageMemoryBarrier MakeImageBarrier(vk::Image image, vk::AccessFlags src_access,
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
        .subresourceRange{
            .aspectMask = vk::ImageAspectFlagBits::eColor,
            .baseMipLevel = 0,
            .levelCount = 1,
            .baseArrayLayer = 0,
            .layerCount = 1,
        },
    };
}

} // namespace

FsrUpscaler::FsrUpscaler(const Instance& instance_, vk::Format format_)
    : instance{instance_}, format{format_} {}

FsrUpscaler::~FsrUpscaler() {
    try {
        instance.GetDevice().waitIdle();
    } catch (...) {
    }
    DestroyImages();
    DestroyStaticResources();
}

void FsrUpscaler::ResetHistory() {
    has_history = false;
    history_index = 0;
    history_initialized = {false, false};
    if (descriptor_pool && !easu_desc_sets.empty()) {
        const vk::Device device = instance.GetDevice();
        try {
            device.waitIdle();
        } catch (...) {
        }
        std::vector<vk::DescriptorSet> to_free;
        to_free.reserve(easu_desc_sets.size());
        for (const auto& [_, ds] : easu_desc_sets) {
            to_free.push_back(ds);
        }
        device.freeDescriptorSets(descriptor_pool, to_free);
        easu_desc_sets.clear();
        easu_desc_set = nullptr;
    }
}

void FsrUpscaler::DestroyStaticResources() {
    const vk::Device device = instance.GetDevice();
    if (easu_pipeline) {
        device.destroyPipeline(easu_pipeline);
        easu_pipeline = nullptr;
    }
    if (temporal_pipeline) {
        device.destroyPipeline(temporal_pipeline);
        temporal_pipeline = nullptr;
    }
    if (rcas_pipeline) {
        device.destroyPipeline(rcas_pipeline);
        rcas_pipeline = nullptr;
    }
    if (easu_pipe_layout) {
        device.destroyPipelineLayout(easu_pipe_layout);
        easu_pipe_layout = nullptr;
    }
    if (temporal_pipe_layout) {
        device.destroyPipelineLayout(temporal_pipe_layout);
        temporal_pipe_layout = nullptr;
    }
    if (rcas_pipe_layout) {
        device.destroyPipelineLayout(rcas_pipe_layout);
        rcas_pipe_layout = nullptr;
    }
    if (descriptor_pool) {
        device.destroyDescriptorPool(descriptor_pool);
        descriptor_pool = nullptr;
    }
    easu_desc_sets.clear();
    if (single_input_dsl) {
        device.destroyDescriptorSetLayout(single_input_dsl);
        single_input_dsl = nullptr;
    }
    if (temporal_dsl) {
        device.destroyDescriptorSetLayout(temporal_dsl);
        temporal_dsl = nullptr;
    }
    if (render_pass) {
        device.destroyRenderPass(render_pass);
        render_pass = nullptr;
    }
    if (linear_sampler) {
        device.destroySampler(linear_sampler);
        linear_sampler = nullptr;
    }
    resources_ready = false;
}

void FsrUpscaler::DestroyImages() {
    const vk::Device device = instance.GetDevice();
    const VmaAllocator allocator = instance.GetAllocator();
    auto destroy_slot = [&](ImageSlot& slot) {
        if (slot.framebuffer) {
            device.destroyFramebuffer(slot.framebuffer);
            slot.framebuffer = nullptr;
        }
        if (slot.view) {
            device.destroyImageView(slot.view);
            slot.view = nullptr;
        }
        if (slot.image) {
            vmaDestroyImage(allocator, slot.image, slot.allocation);
            slot.image = nullptr;
            slot.allocation = nullptr;
        }
    };
    destroy_slot(easu_slot);
    destroy_slot(history_slots[0]);
    destroy_slot(history_slots[1]);
    destroy_slot(output_slot);
    if (descriptor_pool && !easu_desc_sets.empty()) {
        try {
            device.waitIdle();
        } catch (...) {
        }
        std::vector<vk::DescriptorSet> to_free;
        to_free.reserve(easu_desc_sets.size());
        for (const auto& [_, ds] : easu_desc_sets) {
            to_free.push_back(ds);
        }
        device.freeDescriptorSets(descriptor_pool, to_free);
        easu_desc_sets.clear();
    }
    easu_desc_set = nullptr;
    ResetHistory();
}

bool FsrUpscaler::EnsurePipelines() {
    if (resources_ready) {
        return true;
    }
    if (resources_failed) {
        return false;
    }

    const vk::Device device = instance.GetDevice();
    vk::ShaderModule vert_mod{};
    vk::ShaderModule easu_mod{};
    vk::ShaderModule temp_mod{};
    vk::ShaderModule rcas_mod{};

    const auto cleanup_mods = [&] {
        if (vert_mod) device.destroyShaderModule(vert_mod);
        if (easu_mod) device.destroyShaderModule(easu_mod);
        if (temp_mod) device.destroyShaderModule(temp_mod);
        if (rcas_mod) device.destroyShaderModule(rcas_mod);
    };

    try {
        vert_mod = Compile(HostShaders::VULKAN_FSR_FULLSCREEN_VERT,
                           vk::ShaderStageFlagBits::eVertex, device);
        easu_mod = Compile(HostShaders::VULKAN_FSR_EASU_FRAG,
                           vk::ShaderStageFlagBits::eFragment, device);
        temp_mod = Compile(HostShaders::VULKAN_FSR3_TEMPORAL_FRAG,
                           vk::ShaderStageFlagBits::eFragment, device);
        rcas_mod = Compile(HostShaders::VULKAN_FSR_RCAS_FRAG,
                           vk::ShaderStageFlagBits::eFragment, device);
        if (!vert_mod || !easu_mod || !temp_mod || !rcas_mod) {
            cleanup_mods();
            resources_failed = true;
            LOG_ERROR(Render_Vulkan, "Failed to compile AMD FSR shaders");
            return false;
        }

        const vk::SamplerCreateInfo sampler_info{
            .magFilter = vk::Filter::eLinear,
            .minFilter = vk::Filter::eLinear,
            .mipmapMode = vk::SamplerMipmapMode::eNearest,
            .addressModeU = vk::SamplerAddressMode::eClampToEdge,
            .addressModeV = vk::SamplerAddressMode::eClampToEdge,
            .addressModeW = vk::SamplerAddressMode::eClampToEdge,
            .maxLod = 1.0f,
        };
        linear_sampler = device.createSampler(sampler_info);

        const vk::AttachmentDescription color_att{
            .format = format,
            .samples = vk::SampleCountFlagBits::e1,
            .loadOp = vk::AttachmentLoadOp::eDontCare,
            .storeOp = vk::AttachmentStoreOp::eStore,
            .stencilLoadOp = vk::AttachmentLoadOp::eDontCare,
            .stencilStoreOp = vk::AttachmentStoreOp::eDontCare,
            .initialLayout = vk::ImageLayout::eUndefined,
            .finalLayout = vk::ImageLayout::eShaderReadOnlyOptimal,
        };
        const vk::AttachmentReference color_ref{
            .attachment = 0,
            .layout = vk::ImageLayout::eColorAttachmentOptimal,
        };
        const vk::SubpassDescription subpass{
            .pipelineBindPoint = vk::PipelineBindPoint::eGraphics,
            .colorAttachmentCount = 1,
            .pColorAttachments = &color_ref,
        };
        const std::array<vk::SubpassDependency, 2> dependencies{{
            {
                .srcSubpass = VK_SUBPASS_EXTERNAL,
                .dstSubpass = 0,
                .srcStageMask = vk::PipelineStageFlagBits::eFragmentShader,
                .dstStageMask = vk::PipelineStageFlagBits::eColorAttachmentOutput,
                .srcAccessMask = vk::AccessFlagBits::eShaderRead,
                .dstAccessMask = vk::AccessFlagBits::eColorAttachmentWrite,
                .dependencyFlags = vk::DependencyFlagBits::eByRegion,
            },
            {
                .srcSubpass = 0,
                .dstSubpass = VK_SUBPASS_EXTERNAL,
                .srcStageMask = vk::PipelineStageFlagBits::eColorAttachmentOutput,
                .dstStageMask = vk::PipelineStageFlagBits::eFragmentShader,
                .srcAccessMask = vk::AccessFlagBits::eColorAttachmentWrite,
                .dstAccessMask = vk::AccessFlagBits::eShaderRead,
                .dependencyFlags = vk::DependencyFlagBits::eByRegion,
            },
        }};
        render_pass = device.createRenderPass(vk::RenderPassCreateInfo{
            .attachmentCount = 1,
            .pAttachments = &color_att,
            .subpassCount = 1,
            .pSubpasses = &subpass,
            .dependencyCount = static_cast<u32>(dependencies.size()),
            .pDependencies = dependencies.data(),
        });

        const vk::DescriptorSetLayoutBinding single_binding{
            .binding = 0,
            .descriptorType = vk::DescriptorType::eCombinedImageSampler,
            .descriptorCount = 1,
            .stageFlags = vk::ShaderStageFlagBits::eFragment,
        };
        single_input_dsl = device.createDescriptorSetLayout(vk::DescriptorSetLayoutCreateInfo{
            .bindingCount = 1,
            .pBindings = &single_binding,
        });

        const std::array<vk::DescriptorSetLayoutBinding, 2> temporal_bindings{{
            {0, vk::DescriptorType::eCombinedImageSampler, 1, vk::ShaderStageFlagBits::eFragment},
            {1, vk::DescriptorType::eCombinedImageSampler, 1, vk::ShaderStageFlagBits::eFragment},
        }};
        temporal_dsl = device.createDescriptorSetLayout(vk::DescriptorSetLayoutCreateInfo{
            .bindingCount = static_cast<u32>(temporal_bindings.size()),
            .pBindings = temporal_bindings.data(),
        });

        const vk::DescriptorPoolSize pool_size{
            .type = vk::DescriptorType::eCombinedImageSampler,
            .descriptorCount = 64,
        };
        descriptor_pool = device.createDescriptorPool(vk::DescriptorPoolCreateInfo{
            .flags = vk::DescriptorPoolCreateFlagBits::eFreeDescriptorSet,
            .maxSets = 32,
            .poolSizeCount = 1,
            .pPoolSizes = &pool_size,
        });

        std::array<vk::DescriptorSetLayout, 5> alloc_layouts = {
            temporal_dsl,     temporal_dsl,
            single_input_dsl, single_input_dsl, single_input_dsl,
        };
        auto allocated_sets = device.allocateDescriptorSets(vk::DescriptorSetAllocateInfo{
            .descriptorPool = descriptor_pool,
            .descriptorSetCount = static_cast<u32>(alloc_layouts.size()),
            .pSetLayouts = alloc_layouts.data(),
        });
        temporal_desc_sets[0] = allocated_sets[0];
        temporal_desc_sets[1] = allocated_sets[1];
        rcas_desc_sets[0] = allocated_sets[2];
        rcas_desc_sets[1] = allocated_sets[3];
        rcas_desc_sets[2] = allocated_sets[4];

        const vk::PushConstantRange easu_pc{vk::ShaderStageFlagBits::eFragment, 0,
                                            sizeof(EasuPushConstants)};
        easu_pipe_layout = device.createPipelineLayout(vk::PipelineLayoutCreateInfo{
            .setLayoutCount = 1,
            .pSetLayouts = &single_input_dsl,
            .pushConstantRangeCount = 1,
            .pPushConstantRanges = &easu_pc,
        });

        const vk::PushConstantRange temp_pc{vk::ShaderStageFlagBits::eFragment, 0,
                                            sizeof(TemporalPushConstants)};
        temporal_pipe_layout = device.createPipelineLayout(vk::PipelineLayoutCreateInfo{
            .setLayoutCount = 1,
            .pSetLayouts = &temporal_dsl,
            .pushConstantRangeCount = 1,
            .pPushConstantRanges = &temp_pc,
        });

        const vk::PushConstantRange rcas_pc{vk::ShaderStageFlagBits::eFragment, 0,
                                            sizeof(RcasPushConstants)};
        rcas_pipe_layout = device.createPipelineLayout(vk::PipelineLayoutCreateInfo{
            .setLayoutCount = 1,
            .pSetLayouts = &single_input_dsl,
            .pushConstantRangeCount = 1,
            .pPushConstantRanges = &rcas_pc,
        });

        auto build_pipeline = [&](vk::ShaderModule frag_mod, vk::PipelineLayout layout) {
            const std::array<vk::PipelineShaderStageCreateInfo, 2> stages{{
                {.stage = vk::ShaderStageFlagBits::eVertex, .module = vert_mod, .pName = "main"},
                {.stage = vk::ShaderStageFlagBits::eFragment, .module = frag_mod, .pName = "main"},
            }};
            const vk::PipelineVertexInputStateCreateInfo vertex_input{};
            const vk::PipelineInputAssemblyStateCreateInfo input_assembly{
                .topology = vk::PrimitiveTopology::eTriangleList,
            };
            const vk::PipelineViewportStateCreateInfo viewport_state{
                .viewportCount = 1,
                .scissorCount = 1,
            };
            const vk::PipelineRasterizationStateCreateInfo rasterizer{
                .polygonMode = vk::PolygonMode::eFill,
                .cullMode = vk::CullModeFlagBits::eNone,
                .frontFace = vk::FrontFace::eCounterClockwise,
                .lineWidth = 1.0f,
            };
            const vk::PipelineMultisampleStateCreateInfo multisampling{
                .rasterizationSamples = vk::SampleCountFlagBits::e1,
            };
            const vk::PipelineColorBlendAttachmentState blend_att{
                .blendEnable = VK_FALSE,
                .colorWriteMask = vk::ColorComponentFlagBits::eR | vk::ColorComponentFlagBits::eG |
                                  vk::ColorComponentFlagBits::eB | vk::ColorComponentFlagBits::eA,
            };
            const vk::PipelineColorBlendStateCreateInfo color_blending{
                .attachmentCount = 1,
                .pAttachments = &blend_att,
            };
            const std::array<vk::DynamicState, 2> dyn_states{vk::DynamicState::eViewport,
                                                             vk::DynamicState::eScissor};
            const vk::PipelineDynamicStateCreateInfo dynamic_state{
                .dynamicStateCount = static_cast<u32>(dyn_states.size()),
                .pDynamicStates = dyn_states.data(),
            };
            const vk::GraphicsPipelineCreateInfo pipeline_info{
                .stageCount = static_cast<u32>(stages.size()),
                .pStages = stages.data(),
                .pVertexInputState = &vertex_input,
                .pInputAssemblyState = &input_assembly,
                .pViewportState = &viewport_state,
                .pRasterizationState = &rasterizer,
                .pMultisampleState = &multisampling,
                .pColorBlendState = &color_blending,
                .pDynamicState = &dynamic_state,
                .layout = layout,
                .renderPass = render_pass,
                .subpass = 0,
            };
            return device.createGraphicsPipeline({}, pipeline_info).value;
        };

        easu_pipeline = build_pipeline(easu_mod, easu_pipe_layout);
        temporal_pipeline = build_pipeline(temp_mod, temporal_pipe_layout);
        rcas_pipeline = build_pipeline(rcas_mod, rcas_pipe_layout);

        cleanup_mods();
        resources_ready = true;
        return true;
    } catch (const vk::SystemError& err) {
        cleanup_mods();
        DestroyStaticResources();
        resources_failed = true;
        LOG_ERROR(Render_Vulkan, "Failed initializing Vulkan FSR pipelines: {}", err.what());
        return false;
    }
}

void FsrUpscaler::EnsureImages(vk::Extent2D easu_extent, vk::Extent2D out_extent,
                               vk::Format new_format) {
    if (easu_target_extent == easu_extent && target_extent == out_extent && format == new_format &&
        easu_slot.image && output_slot.image) {
        return;
    }
    try {
        instance.GetDevice().waitIdle();
    } catch (...) {
    }
    DestroyImages();
    format = new_format;
    easu_target_extent = easu_extent;
    target_extent = out_extent;

    const vk::Device device = instance.GetDevice();
    const VmaAllocator allocator = instance.GetAllocator();

    auto create_slot = [&](ImageSlot& slot, vk::Extent2D slot_extent) {
        const vk::ImageCreateInfo image_info{
            .imageType = vk::ImageType::e2D,
            .format = format,
            .extent = {slot_extent.width, slot_extent.height, 1},
            .mipLevels = 1,
            .arrayLayers = 1,
            .samples = vk::SampleCountFlagBits::e1,
            .tiling = vk::ImageTiling::eOptimal,
            .usage = vk::ImageUsageFlagBits::eColorAttachment | vk::ImageUsageFlagBits::eSampled |
                     vk::ImageUsageFlagBits::eTransferSrc,
            .initialLayout = vk::ImageLayout::eUndefined,
        };
        const VmaAllocationCreateInfo alloc_info{
            .flags = VMA_ALLOCATION_CREATE_WITHIN_BUDGET_BIT,
            .usage = VMA_MEMORY_USAGE_AUTO_PREFER_DEVICE,
        };
        VkImage unsafe_img{};
        const VkImageCreateInfo raw_info = static_cast<VkImageCreateInfo>(image_info);
        if (vmaCreateImage(allocator, &raw_info, &alloc_info, &unsafe_img, &slot.allocation,
                           nullptr) != VK_SUCCESS) {
            LOG_ERROR(Render_Vulkan, "Failed allocating FSR intermediate image");
            return false;
        }
        slot.image = vk::Image{unsafe_img};
        slot.view = device.createImageView(vk::ImageViewCreateInfo{
            .image = slot.image,
            .viewType = vk::ImageViewType::e2D,
            .format = format,
            .subresourceRange{vk::ImageAspectFlagBits::eColor, 0, 1, 0, 1},
        });
        slot.framebuffer = device.createFramebuffer(vk::FramebufferCreateInfo{
            .renderPass = render_pass,
            .attachmentCount = 1,
            .pAttachments = &slot.view,
            .width = slot_extent.width,
            .height = slot_extent.height,
            .layers = 1,
        });
        return true;
    };

    if (!create_slot(easu_slot, easu_extent) || !create_slot(history_slots[0], easu_extent) ||
        !create_slot(history_slots[1], easu_extent) || !create_slot(output_slot, out_extent)) {
        DestroyImages();
        resources_failed = true;
        return;
    }

    // Pre-bind fixed ping-pong descriptor sets (source image updated separately when changed)
    const vk::DescriptorImageInfo easu_img{
        linear_sampler, easu_slot.view, vk::ImageLayout::eShaderReadOnlyOptimal};
    const vk::DescriptorImageInfo hist0_img{
        linear_sampler, history_slots[0].view, vk::ImageLayout::eShaderReadOnlyOptimal};
    const vk::DescriptorImageInfo hist1_img{
        linear_sampler, history_slots[1].view, vk::ImageLayout::eShaderReadOnlyOptimal};

    const std::array<vk::WriteDescriptorSet, 7> writes{{
        // temporal_desc_sets[0] writes into history_slots[0], reads easu + history_slots[1]
        {.dstSet = temporal_desc_sets[0], .dstBinding = 0, .descriptorCount = 1,
         .descriptorType = vk::DescriptorType::eCombinedImageSampler, .pImageInfo = &easu_img},
        {.dstSet = temporal_desc_sets[0], .dstBinding = 1, .descriptorCount = 1,
         .descriptorType = vk::DescriptorType::eCombinedImageSampler, .pImageInfo = &hist1_img},
        // temporal_desc_sets[1] writes into history_slots[1], reads easu + history_slots[0]
        {.dstSet = temporal_desc_sets[1], .dstBinding = 0, .descriptorCount = 1,
         .descriptorType = vk::DescriptorType::eCombinedImageSampler, .pImageInfo = &easu_img},
        {.dstSet = temporal_desc_sets[1], .dstBinding = 1, .descriptorCount = 1,
         .descriptorType = vk::DescriptorType::eCombinedImageSampler, .pImageInfo = &hist0_img},
        // rcas_desc_sets[0] reads history_slots[0], [1] reads history_slots[1], [2] reads easu
        {.dstSet = rcas_desc_sets[0], .dstBinding = 0, .descriptorCount = 1,
         .descriptorType = vk::DescriptorType::eCombinedImageSampler, .pImageInfo = &hist0_img},
        {.dstSet = rcas_desc_sets[1], .dstBinding = 0, .descriptorCount = 1,
         .descriptorType = vk::DescriptorType::eCombinedImageSampler, .pImageInfo = &hist1_img},
        {.dstSet = rcas_desc_sets[2], .dstBinding = 0, .descriptorCount = 1,
         .descriptorType = vk::DescriptorType::eCombinedImageSampler, .pImageInfo = &easu_img},
    }};
    device.updateDescriptorSets(writes, {});
}

vk::DescriptorSet FsrUpscaler::GetOrCreateEasuDescriptorSet(vk::ImageView source_image_view) {
    const auto raw_key = static_cast<std::uint64_t>(
        reinterpret_cast<std::uintptr_t>(static_cast<VkImageView>(source_image_view)));
    if (const auto it = easu_desc_sets.find(raw_key); it != easu_desc_sets.end()) {
        return it->second;
    }
    const vk::Device device = instance.GetDevice();
    if (easu_desc_sets.size() >= 24) {
        try {
            device.waitIdle();
        } catch (...) {
        }
        std::vector<vk::DescriptorSet> to_free;
        to_free.reserve(easu_desc_sets.size());
        for (const auto& [_, ds] : easu_desc_sets) {
            to_free.push_back(ds);
        }
        device.freeDescriptorSets(descriptor_pool, to_free);
        easu_desc_sets.clear();
    }
    auto allocated = device.allocateDescriptorSets(vk::DescriptorSetAllocateInfo{
        .descriptorPool = descriptor_pool,
        .descriptorSetCount = 1,
        .pSetLayouts = &single_input_dsl,
    });
    const vk::DescriptorSet ds = allocated[0];
    const vk::DescriptorImageInfo src_info{
        linear_sampler, source_image_view, vk::ImageLayout::eShaderReadOnlyOptimal};
    const vk::WriteDescriptorSet write{
        .dstSet = ds,
        .dstBinding = 0,
        .descriptorCount = 1,
        .descriptorType = vk::DescriptorType::eCombinedImageSampler,
        .pImageInfo = &src_info,
    };
    device.updateDescriptorSets(1, &write, 0, nullptr);
    easu_desc_sets.emplace(raw_key, ds);
    return ds;
}

void FsrUpscaler::UpdateDescriptors(vk::ImageView source_image_view) {
    easu_desc_set = GetOrCreateEasuDescriptorSet(source_image_view);
}

FsrUpscaler::OutputFrame FsrUpscaler::Apply(vk::CommandBuffer cmdbuf, vk::Image source_image,
                                            vk::ImageView source_image_view,
                                            vk::Extent2D src_extent, vk::Extent2D dst_extent,
                                            Settings::FsrMode mode, u32 sharpness_pct,
                                            float temporal_weight, float render_scale) {
    if (mode == Settings::FsrMode::Off || src_extent.width == 0 || src_extent.height == 0 ||
        dst_extent.width == 0 || dst_extent.height == 0) {
        return {};
    }
    if (!EnsurePipelines()) {
        return {};
    }
    const float clamped_scale = std::clamp(render_scale, 0.33f, 1.0f);
    const vk::Extent2D easu_extent{
        (clamped_scale < 0.999f && dst_extent.width > src_extent.width)
            ? std::clamp<u32>(static_cast<u32>(std::lround(dst_extent.width * clamped_scale)),
                              src_extent.width, dst_extent.width)
            : dst_extent.width,
        (clamped_scale < 0.999f && dst_extent.height > src_extent.height)
            ? std::clamp<u32>(static_cast<u32>(std::lround(dst_extent.height * clamped_scale)),
                              src_extent.height, dst_extent.height)
            : dst_extent.height,
    };
    EnsureImages(easu_extent, dst_extent, format);
    if (!easu_slot.image || !output_slot.image) {
        return {};
    }
    if (last_mode != mode) {
        ResetHistory();
        last_mode = mode;
    }
    UpdateDescriptors(source_image_view);

    const vk::Viewport easu_viewport{
        .x = 0.0f,
        .y = 0.0f,
        .width = static_cast<float>(easu_extent.width),
        .height = static_cast<float>(easu_extent.height),
        .minDepth = 0.0f,
        .maxDepth = 1.0f,
    };
    const vk::Rect2D easu_scissor{{0, 0}, easu_extent};
    const vk::Viewport out_viewport{
        .x = 0.0f,
        .y = 0.0f,
        .width = static_cast<float>(dst_extent.width),
        .height = static_cast<float>(dst_extent.height),
        .minDepth = 0.0f,
        .maxDepth = 1.0f,
    };
    const vk::Rect2D out_scissor{{0, 0}, dst_extent};

    // Pass 1: EASU (source -> easu_slot)
    EasuPushConstants easu_pc{};
    FillFsrEasuCon(easu_pc, static_cast<float>(src_extent.width),
                   static_cast<float>(src_extent.height), static_cast<float>(easu_extent.width),
                   static_cast<float>(easu_extent.height));
    cmdbuf.beginRenderPass(vk::RenderPassBeginInfo{
        .renderPass = render_pass,
        .framebuffer = easu_slot.framebuffer,
        .renderArea = easu_scissor,
    }, vk::SubpassContents::eInline);
    cmdbuf.setViewport(0, 1, &easu_viewport);
    cmdbuf.setScissor(0, 1, &easu_scissor);
    cmdbuf.bindPipeline(vk::PipelineBindPoint::eGraphics, easu_pipeline);
    cmdbuf.bindDescriptorSets(vk::PipelineBindPoint::eGraphics, easu_pipe_layout, 0, 1,
                              &easu_desc_set, 0, nullptr);
    cmdbuf.pushConstants(easu_pipe_layout, vk::ShaderStageFlagBits::eFragment, 0,
                         sizeof(EasuPushConstants), &easu_pc);
    cmdbuf.draw(3, 1, 0, 0);
    cmdbuf.endRenderPass();

    vk::DescriptorSet rcas_input_set = rcas_desc_sets[2];
    if (mode == Settings::FsrMode::Fsr3) {
        const u32 write_idx = history_index;
        const u32 prev_idx = 1u - write_idx;
        if (!history_initialized[prev_idx]) {
            const auto init_hist_barrier = MakeImageBarrier(
                history_slots[prev_idx].image, vk::AccessFlagBits::eNone,
                vk::AccessFlagBits::eShaderRead, vk::ImageLayout::eUndefined,
                vk::ImageLayout::eShaderReadOnlyOptimal);
            cmdbuf.pipelineBarrier(vk::PipelineStageFlagBits::eTopOfPipe,
                                   vk::PipelineStageFlagBits::eFragmentShader, {}, {}, {},
                                   init_hist_barrier);
            history_initialized[prev_idx] = true;
        }

        const TemporalPushConstants temp_pc{
            .blend_weight = temporal_weight,
            .has_history = has_history ? 1.0f : 0.0f,
            .inv_width = 1.0f / static_cast<float>(easu_extent.width),
            .inv_height = 1.0f / static_cast<float>(easu_extent.height),
        };
        cmdbuf.beginRenderPass(vk::RenderPassBeginInfo{
            .renderPass = render_pass,
            .framebuffer = history_slots[write_idx].framebuffer,
            .renderArea = easu_scissor,
        }, vk::SubpassContents::eInline);
        cmdbuf.setViewport(0, 1, &easu_viewport);
        cmdbuf.setScissor(0, 1, &easu_scissor);
        cmdbuf.bindPipeline(vk::PipelineBindPoint::eGraphics, temporal_pipeline);
        cmdbuf.bindDescriptorSets(vk::PipelineBindPoint::eGraphics, temporal_pipe_layout, 0, 1,
                                  &temporal_desc_sets[write_idx], 0, nullptr);
        cmdbuf.pushConstants(temporal_pipe_layout, vk::ShaderStageFlagBits::eFragment, 0,
                             sizeof(TemporalPushConstants), &temp_pc);
        cmdbuf.draw(3, 1, 0, 0);
        cmdbuf.endRenderPass();

        history_initialized[write_idx] = true;
        has_history = true;
        rcas_input_set = rcas_desc_sets[write_idx];
        history_index = prev_idx;
    }

    // Pass 3: RCAS (easu/temporal -> output_slot)
    RcasPushConstants rcas_pc{};
    FillFsrRcasCon(rcas_pc, sharpness_pct);
    cmdbuf.beginRenderPass(vk::RenderPassBeginInfo{
        .renderPass = render_pass,
        .framebuffer = output_slot.framebuffer,
        .renderArea = out_scissor,
    }, vk::SubpassContents::eInline);
    cmdbuf.setViewport(0, 1, &out_viewport);
    cmdbuf.setScissor(0, 1, &out_scissor);
    cmdbuf.bindPipeline(vk::PipelineBindPoint::eGraphics, rcas_pipeline);
    cmdbuf.bindDescriptorSets(vk::PipelineBindPoint::eGraphics, rcas_pipe_layout, 0, 1,
                              &rcas_input_set, 0, nullptr);
    cmdbuf.pushConstants(rcas_pipe_layout, vk::ShaderStageFlagBits::eFragment, 0,
                         sizeof(RcasPushConstants), &rcas_pc);
    cmdbuf.draw(3, 1, 0, 0);
    cmdbuf.endRenderPass();

    // Transition output_slot to TransferSrcOptimal so caller can blit/copy directly to swapchain
    const auto post_barrier = MakeImageBarrier(
        output_slot.image, vk::AccessFlagBits::eColorAttachmentWrite,
        vk::AccessFlagBits::eTransferRead, vk::ImageLayout::eShaderReadOnlyOptimal,
        vk::ImageLayout::eTransferSrcOptimal);
    cmdbuf.pipelineBarrier(vk::PipelineStageFlagBits::eColorAttachmentOutput,
                           vk::PipelineStageFlagBits::eTransfer, {}, {}, {}, post_barrier);

    return OutputFrame{
        .image = output_slot.image,
        .image_view = output_slot.view,
        .extent = dst_extent,
    };
}

} // namespace Vulkan
