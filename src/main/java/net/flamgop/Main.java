package net.flamgop;

import net.flamgop.vulkanic.command.VulkanicCommandBuffer;
import net.flamgop.vulkanic.command.VulkanicCommandBufferLevel;
import net.flamgop.vulkanic.command.VulkanicCommandPool;
import net.flamgop.vulkanic.core.*;
import net.flamgop.vulkanic.memory.*;
import net.flamgop.vulkanic.memory.image.VulkanicSharingMode;
import net.flamgop.vulkanic.pipeline.*;
import net.flamgop.vulkanic.pipeline.descriptor.*;
import net.flamgop.vulkanic.sync.VulkanicFence;
import net.flamgop.vulkanic.util.EnumIntBitset;
import net.flamgop.vulkanic.util.VkUtil;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.List;

public class Main {

    static void main() {
        VulkanicInstance instance = new VulkanicInstance(
                new VulkanicApplicationInfo(
                        "compute test", new ApiVersion(1, 0, 0, 0),
                        "compute test engine", new ApiVersion(1, 0, 0, 0),
                        ApiVersion.VULKAN_1_3 // note: vulkanic is kinda designed for vk1.3
                ),
                List.of(),
                List.of("VK_EXT_debug_utils"),
                (severity, flags, vulkanicDebugCallbackData) -> {
                    System.out.println("DEBUG: " + vulkanicDebugCallbackData.message());
                    return false;
                }
        );

        VulkanicPhysicalDevice physicalDevice = instance.enumeratePhysicalDevices().getFirst(); // note: you really should pick the best device for your purposes, you can query device features and properties. For this case, I'm just using the first device
        int queueFamily = physicalDevice.queueFamilyProperties()
                .stream()
                .filter(props -> props.queueFlags().contains(VulkanicQueueFlag.COMPUTE))
                .findFirst().orElseThrow() // note that queues that are lower on the list tend to be more featured, but this isn't spec defined so don't rely on it
                .index(); // stream api ftw

        VulkanicDeviceFeatures features = new VulkanicDeviceFeatures(); // eventually, this will have every feature possibly supported by vulkan in it. right now I add them as needed because there are like hundreds

        VulkanicDevice device = new VulkanicDevice(
                physicalDevice,
                List.of(),
                List.of(),
                List.of(new VulkanicQueueInfo(
                        EnumIntBitset.of(),
                        queueFamily, 1.0f
                )),
                features
        );

        VulkanicAllocator allocator = new VulkanicAllocator(instance, physicalDevice, device);

        VulkanicCommandPool commandPool = device.createCommandPool(
                EnumIntBitset.of(),
                device.queueFamily(0) // note: this index is based on the order of the queueInfos you passed to VulkanicDevice's constructor, so 0 here is the first queue family you put into the queue info list
        );
        VulkanicCommandBuffer commandBuffer = commandPool.allocateCommandBuffer(VulkanicCommandBufferLevel.PRIMARY);

        VulkanicShaderModule shaderModule;
        try {
            ByteBuffer pCode = ResourceHelper.loadFromResources("test.spv");
            shaderModule = device.createShaderModule(pCode);
            MemoryUtil.memFree(pCode);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }

        VulkanicDescriptorSetLayout computeDescriptorSetLayout = device.createDescriptorSetLayout(
                EnumIntBitset.of(),
                List.of(
                        new VulkanicDescriptorSetLayoutBinding(0, VulkanicDescriptorType.STORAGE_BUFFER, 1, EnumIntBitset.of(VulkanicShaderStage.COMPUTE), List.of())
                )
        );

        VulkanicPipelineLayout computePipelineLayout = device.createPipelineLayout(
                List.of(
                        computeDescriptorSetLayout
                ),
                List.of(
                        new VulkanicPushConstantRange( // you instantiate this directly, but not the descriptor set layout because descriptor set layouts are a native vulkan object, whereas this is just some data
                                EnumIntBitset.of(VulkanicShaderStage.COMPUTE),
                                0, VulkanicDeviceSize.ofBytes(Float.BYTES) // eventually I'll make a neater api for this, but for now you count your own bytes
                        )
                )
        );

        VulkanicPipeline computePipeline = device.createComputePipeline(computePipelineLayout, new VulkanicPipelineShaderStage(
                VulkanicShaderStage.COMPUTE,
                "main",
                shaderModule
        ));

        VulkanicDescriptorPool descriptorPool = device.createDescriptorPool(EnumIntBitset.of(), 1, List.of(
                new VulkanicDescriptorPoolSize(VulkanicDescriptorType.STORAGE_BUFFER, 1)
        ));
        VulkanicDescriptorSet computeDescriptorSet = descriptorPool.allocate(List.of(computeDescriptorSetLayout))[0]; // this creates one descriptor set for every layout in the given list. Pass the same layout multiple times for multiple sets

        VulkanicBuffer outputBuffer = allocator.createBuffer(
                new VulkanicBufferCreateInfo(
                        VulkanicDeviceSize.ofBytes(Float.BYTES),
                        EnumIntBitset.of(VulkanicBufferUsageFlag.STORAGE_BUFFER), // note: if you enable the bufferDeviceAddress feature, this usage bitset needs to include SHADER_DEVICE_ADDRESS, or you will get a cpu-side crash
                        VulkanicSharingMode.EXCLUSIVE,
                        0
                ),
                new VulkanicAllocationCreateInfo(
                        EnumIntBitset.of(),
                        VulkanicMemoryUsage.AUTO,
                        EnumIntBitset.of(VulkanicMemoryPropertyFlag.HOST_VISIBLE), // note: this NEEDS to be visible otherwise we can't read it on the cpu.
                        EnumIntBitset.of(), 0
                )
        );

        device.updateDescriptorSet(List.of(
                new VulkanicWriteDescriptorSet(computeDescriptorSet, 0, 0, 1, VulkanicDescriptorType.STORAGE_BUFFER, null, List.of(
                        new VulkanicDescriptorBufferInfo(outputBuffer, 0, -1) // -1 is shorthand in most places for "all of it", for some reason vulkan uses ~0 instead of just writing -1 (why??)
                ), null)
        ));

        commandBuffer.begin(EnumIntBitset.of());

        // record your commands
        commandBuffer.bindPipeline(VulkanicPipelineBindPoint.COMPUTE, computePipeline);
        commandBuffer.bindDescriptorSet(VulkanicPipelineBindPoint.COMPUTE, computePipelineLayout, 0, computeDescriptorSet, null);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            commandBuffer.pushConstants(computePipelineLayout, EnumIntBitset.of(VulkanicShaderStage.COMPUTE), 0, MemoryUtil.memByteBuffer(stack.floats(2.0f)));
        }

        commandBuffer.dispatch(1,1,1);

        commandBuffer.end();

        VulkanicFence fence = device.createFence(EnumIntBitset.of());

        device.queueFamily(0).queue(0).submit(fence, List.of(), List.of(), commandBuffer); // note: this signals the fence when it's done, you can wait on the fence as seen below. If you pass semaphores in the waitSemaphores parameter, it will wait for the semaphore to be signaled before it runs this submit, and if you pass semaphores in the signalSemaphores parameter, it will signal those semaphores when it's done. This is useful in graphics, less so in compute.

        fence.waitFor(VkUtil.FOREVER);

        outputBuffer.invalidate(); // because it's only HOST_VISIBLE and not HOST_COHERENT, we need to invalidate the cpu side buffer to read it back from the gpu

        try (MappedMemory mapped = outputBuffer.map()) {
            float output = mapped.getFloat(0);
            System.out.println("2 * 2 = " + output);
        }

        // note: almost every vulkanic object that involves native resources implements AutoCloseable. This example leaks everything, because I'm lazy.
    }
}
