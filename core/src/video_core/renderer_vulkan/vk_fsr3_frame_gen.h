// Copyright 2026 STORM 3DS Project
// Licensed under GPLv3 or any later version

#pragma once

#include "common/common_types.h"
#include "video_core/renderer_vulkan/vk_common.h"

VK_DEFINE_HANDLE(VmaAllocation)

namespace Vulkan {

class Instance;

/// AMD FSR 3 Compute Optical Flow + Bilateral Frame Interpolation (60 -> 120 FPS).
class Fsr3FrameGen final {
public:
    explicit Fsr3FrameGen(const Instance& instance);
    ~Fsr3FrameGen();

    /// Records optical flow + frame interpolation from `current_src` (must be TransferSrcOptimal).
    /// Restores `current_src` to `TransferSrcOptimal`.
    /// Returns true if an interpolated frame is ready inside `GetGeneratedImage()`.
    bool PrepareAndGenerate(vk::CommandBuffer cmdbuf, vk::Image current_src, vk::Extent2D extent);

    [[nodiscard]] vk::Image GetGeneratedImage() const noexcept {
        return interp_frame.image;
    }

    [[nodiscard]] vk::Extent2D GetExtent() const noexcept {
        return target_extent;
    }

    void Reset();

private:
    struct ComputeImage {
        vk::Image image{};
        vk::ImageView view{};
        VmaAllocation allocation{};
        bool initialized{false};
    };

    bool EnsurePipelines();
    void EnsureImages(vk::Extent2D extent);
    void DestroyImages();
    void DestroyStaticResources();

    const Instance& instance;
    vk::Extent2D target_extent{};
    vk::Extent2D flow_extent{};
    bool resources_ready{false};
    bool resources_failed{false};
    bool has_history{false};

    vk::Sampler linear_sampler{};
    vk::DescriptorSetLayout flow_dsl{};
    vk::DescriptorSetLayout interp_dsl{};
    vk::DescriptorPool descriptor_pool{};
    vk::DescriptorSet flow_desc_set{};
    vk::DescriptorSet interp_desc_set{};

    vk::PipelineLayout flow_pipe_layout{};
    vk::PipelineLayout interp_pipe_layout{};
    vk::Pipeline flow_pipeline{};
    vk::Pipeline interp_pipeline{};

    ComputeImage curr_frame{};
    ComputeImage prev_frame{};
    ComputeImage motion_vectors{};
    ComputeImage interp_frame{};
};

} // namespace Vulkan
