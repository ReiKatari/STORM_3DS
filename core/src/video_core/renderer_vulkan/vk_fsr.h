// Copyright 2026 STORM 3DS Project
// Licensed under GPLv3 or any later version

#pragma once

#include <array>
#include <cstdint>
#include <unordered_map>
#include "common/common_types.h"
#include "common/settings.h"
#include "video_core/renderer_vulkan/vk_common.h"

VK_DEFINE_HANDLE(VmaAllocation)

namespace Vulkan {

class Instance;

class FsrUpscaler final {
public:
    struct OutputFrame {
        vk::Image image{};
        vk::ImageView image_view{};
        vk::Extent2D extent{};
    };

    explicit FsrUpscaler(const Instance& instance, vk::Format format);
    ~FsrUpscaler();

    /// Applies AMD FSR 1 (EASU + RCAS) or AMD FSR 3 (EASU + Temporal + RCAS).
    /// Expects `source_image` in `vk::ImageLayout::eShaderReadOnlyOptimal`.
    /// Returns output image in `vk::ImageLayout::eTransferSrcOptimal`.
    OutputFrame Apply(vk::CommandBuffer cmdbuf, vk::Image source_image,
                      vk::ImageView source_image_view, vk::Extent2D src_extent,
                      vk::Extent2D dst_extent, Settings::FsrMode mode, u32 sharpness_pct,
                      float temporal_weight, float render_scale = 1.0f);

    void ResetHistory();

private:
    struct ImageSlot {
        vk::Image image{};
        vk::ImageView view{};
        VmaAllocation allocation{};
        vk::Framebuffer framebuffer{};
    };

    bool EnsurePipelines();
    void EnsureImages(vk::Extent2D easu_extent, vk::Extent2D out_extent, vk::Format format);
    void DestroyImages();
    void DestroyStaticResources();
    void UpdateDescriptors(vk::ImageView source_image_view);
    vk::DescriptorSet GetOrCreateEasuDescriptorSet(vk::ImageView source_image_view);

    const Instance& instance;
    vk::Format format{vk::Format::eUndefined};
    vk::Extent2D easu_target_extent{};
    vk::Extent2D target_extent{};
    bool resources_ready{false};
    bool resources_failed{false};

    vk::Sampler linear_sampler{};
    vk::RenderPass render_pass{};

    vk::DescriptorSetLayout single_input_dsl{};
    vk::DescriptorSetLayout temporal_dsl{};
    vk::DescriptorPool descriptor_pool{};

    vk::DescriptorSet easu_desc_set{};
    std::unordered_map<std::uint64_t, vk::DescriptorSet> easu_desc_sets{};
    std::array<vk::DescriptorSet, 2> temporal_desc_sets{};
    std::array<vk::DescriptorSet, 3> rcas_desc_sets{};

    vk::PipelineLayout easu_pipe_layout{};
    vk::PipelineLayout temporal_pipe_layout{};
    vk::PipelineLayout rcas_pipe_layout{};

    vk::Pipeline easu_pipeline{};
    vk::Pipeline temporal_pipeline{};
    vk::Pipeline rcas_pipeline{};

    ImageSlot easu_slot{};
    std::array<ImageSlot, 2> history_slots{};
    ImageSlot output_slot{};

    std::array<bool, 2> history_initialized{false, false};
    u32 history_index{0};
    bool has_history{false};
    Settings::FsrMode last_mode{Settings::FsrMode::Off};
};

} // namespace Vulkan
