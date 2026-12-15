package smc.smedit.util.lwjgl.win;

import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.system.MemoryUtil.NULL;
import static org.lwjgl.system.macosx.ObjCRuntime.objc_getClass;
import static org.lwjgl.system.macosx.ObjCRuntime.sel_getUid;
import static org.lwjgl.vulkan.EXTMetalSurface.*;
import static org.lwjgl.vulkan.KHRSurface.*;
import static org.lwjgl.vulkan.KHRSwapchain.*;
import static org.lwjgl.vulkan.VK10.*;

import java.awt.AWTException;
import java.awt.Canvas;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

import org.joml.Matrix4f;
import org.lwjgl.PointerBuffer;
import org.lwjgl.awt.AWT;
import org.lwjgl.awt.MacOSX;
import org.lwjgl.system.JNI;
import org.lwjgl.system.Platform;
import org.lwjgl.system.macosx.ObjCRuntime;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.*;
import org.lwjgl.vulkan.awt.AWTVK;

import smc.smedit.util.jgl.obj.tri.JGLObj;
import smc.smedit.vecmath.Color4f;

/**
 * Vulkan backend, presenting into the viewport's AWT {@link Canvas} through
 * lwjgl3-awt's {@link AWTVK} surface (Win32, X11, or a CAMetalLayer on macOS via
 * MoltenVK). Startup follows StarMade's {@code VulkanGraphicsDevice.init}: any
 * failure — no loader/ICD, instance, surface, no device with the swapchain
 * extension and a graphics+present queue, logical device, pools — throws from
 * the constructor (after freeing what was made), and the canvas falls back to
 * OpenGL. Afterwards {@code VK_ERROR_DEVICE_LOST} surfaces as a
 * {@link RenderDevice.DeviceLostException}; there is no live backend switch.
 * {@code OUT_OF_DATE}/{@code SUBOPTIMAL} and size changes rebuild the swapchain.
 */
public final class VulkanRenderDevice implements RenderDevice {

    private static final Logger LOG =
            Logger.getLogger(VulkanRenderDevice.class.getName());

    /** Test hook (StarMade's DEBUG_FORCE_VULKAN_FAILURE): fail init to exercise the GL fallback. */
    public static final boolean DEBUG_FORCE_FAILURE = Boolean.getBoolean("smedit.debugForceVulkanFailure");

    private static final int FRAMES_IN_FLIGHT = 2;
    private static final int MAX_TEXTURES = 1024;
    private static final int MIP_LEVELS = 5; // GL_TEXTURE_MAX_LEVEL 4
    private static final int VERTEX_STRIDE = MeshData.STRIDE * 4;
    /**
     * mat4 mvp, mat4 shadow matrix, vec4 tint, then Shading's four vec4s. Past the
     * 128 bytes Vulkan guarantees, but every desktop driver (and MoltenVK) gives 256;
     * a device that doesn't is passed over for the OpenGL backend.
     */
    private static final int PUSH_SIZE = 208;
    private static final int PUSH_SHADOW_MAT = 64;
    private static final int PUSH_TINT = 128;
    private static final int PUSH_SHADING = 144;
    private static final int PUSH_STAGES = VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT;
    /** GL clip space (y up, z in [-w,w]) -> Vulkan (y down, z in [0,w]). */
    private final float[] mShade = new float[Shading.FLOATS];
    private static final Matrix4f GL_TO_VK = new Matrix4f().translation(0, 0, 0.5f).scale(1, -1, 0.5f);

    private record Buf(long buffer, long memory) {
    }

    private record Mesh(Buf vertices, Buf indices, int count, boolean lines) {
    }

    private record Tex(long image, long memory, long view, long set) {
    }

    // Sun shadow map (see ShadowMap): a sampled depth image drawn by its own render pass and pipeline.
    private int mShadowFormat;
    private boolean mShadowLinear;
    private long mShadowSetLayout;
    private long mShadowSet;
    private long mShadowSampler;
    private long mShadowRenderPass;
    private long mShadowVertModule;
    private long mShadowPipeline;
    private Tex mShadowImage;
    private long mShadowFramebuffer;
    private int mShadowSize;
    private ShadowMap.Frame mShadowFrame;
    private final Matrix4f mShadowMat = new Matrix4f();

    private static final long OBJC_MSG_SEND = Platform.get() == Platform.MACOSX
            ? ObjCRuntime.getLibrary().getFunctionAddress("objc_msgSend") : NULL;

    private VkInstance mInstance;
    private long mMetalLayer;
    private long mSurfaceLayers;
    private long mSurface;
    private VkPhysicalDevice mPhysical;
    private String mDeviceName;
    private int mQueueFamily;
    private VkDevice mDevice;
    private VkQueue mQueue;
    private final VkPhysicalDeviceMemoryProperties mMemProps = VkPhysicalDeviceMemoryProperties.calloc();
    private boolean mAnisotropy;
    private float mMaxAnisotropy;

    private int mColorFormat;
    private int mColorSpace;
    private int mDepthFormat;
    private long mRenderPass;
    private long mSetLayout;
    private long mPipelineLayout;
    private long mVertModule;
    private long mFragModule;
    private final Map<Integer, Long> mPipelines = new HashMap<>();
    private long mSampler;
    private long mDescriptorPool;

    private long mCommandPool;
    private final VkCommandBuffer[] mCommands = new VkCommandBuffer[FRAMES_IN_FLIGHT];
    private final long[] mFences = new long[FRAMES_IN_FLIGHT];
    private final long[] mAcquired = new long[FRAMES_IN_FLIGHT];
    @SuppressWarnings("unchecked")
    private final List<Runnable>[] mDeferred = new List[]{new ArrayList<>(), new ArrayList<>()};

    private long mSwapchain;
    private int mExtentW;
    private int mExtentH;
    private int mWantW;
    private int mWantH;
    private boolean mStale;
    private long[] mImageViews = new long[0];
    private long[] mFramebuffers = new long[0];
    private long[] mRendered = new long[0];
    private Tex mDepth;

    private Tex mWhite;
    private final Map<Integer, Tex> mTextures = new HashMap<>();
    /** The JGLTextureCache revision each entry of {@link #mTextures} was uploaded from. */
    private final Map<Integer, Integer> mTextureRevisions = new HashMap<>();
    private final MeshData.Cache<Mesh> mMeshes = new MeshData.Cache<>(this::upload, m -> defer(() -> free(m)));

    private int mFrame;
    private int mImage;
    private VkCommandBuffer mCmd;
    private long mBoundPipeline;

    /** An offscreen colour + depth target and its host-readable copy, while an image capture runs. */
    private record Capture(int w, int h, Tex color, Tex depth, long framebuffer, Buf readback) {
    }

    /** Non-null between {@link #beginCapture} and {@link #endCapture}: frames draw offscreen. */
    private Capture mCapture;
    /** Whether a frame has been drawn into {@link #mCapture} and copied out. */
    private boolean mCaptureDrawn;
    /** {@link #mRenderPass} with the colour left ready to copy out. Made on the first capture. */
    private long mCaptureRenderPass;

    /**
     * Brings up Vulkan on {@code canvas}, which must be displayable (have a native
     * peer). Throws — with a reason fit for the user — if Vulkan can't run here.
     */
    public VulkanRenderDevice(Canvas canvas) {
        try {
            if (DEBUG_FORCE_FAILURE) {
                throw new IllegalStateException("forced by -Dsmedit.debugForceVulkanFailure");
            }
            createInstance();
            mSurface = Platform.get() == Platform.MACOSX ? macSurface(canvas) : AWTVK.create(canvas, mInstance);
            pickPhysicalDevice();
            createDevice();
            createRenderPassAndPipelineLayout();
            createCommandsAndSync();
            ensureShadowMap(1); // lit draws always sample a map: a 1x1 "all lit" one until shadows are on
            mWhite = texture(ByteBuffer.allocateDirect(4).put(new byte[]{-1, -1, -1, -1}).flip(), 1, 1);
        } catch (Throwable t) {
            dispose();
            if (t instanceof RuntimeException r) {
                throw r;
            }
            if (t instanceof Error e) {
                throw e;
            }
            throw new IllegalStateException(t.getMessage(), t);
        }
    }

    /**
     * macOS surface. lwjgl3-awt's AWTVK hosts the Vulkan surface in an MTKView's
     * backing layer; AppKit keeps managing that view, and a few seconds in the
     * viewport went blank while the swapchain kept presenting. So we attach a bare
     * CAMetalLayer that only MoltenVK draws to, set on AWT's per-component JAWT
     * surface layers on the main thread (as lwjgl3-awt's GL canvas does). AWT
     * moves and sizes that layer whenever the canvas is reshaped.
     */
    private long macSurface(Canvas canvas) throws AWTException {
        long layer = msgSend(objc_getClass("CAMetalLayer"), "layer");
        msgSend(layer, "retain");
        try (AWT awt = new AWT(canvas)) {
            mSurfaceLayers = awt.getPlatformInfo();
            JNI.callPPPPV(mSurfaceLayers, sel_getUid("performSelectorOnMainThread:withObject:waitUntilDone:"),
                    sel_getUid("setLayer:"), layer, ObjCRuntime.YES, OBJC_MSG_SEND);
        }
        mMetalLayer = layer; // AWT sizes it on the next reshape (JGLCanvas nudges one)
        try (MemoryStack stack = stackPush()) {
            LongBuffer p = stack.mallocLong(1);
            check(vkCreateMetalSurfaceEXT(mInstance, VkMetalSurfaceCreateInfoEXT.calloc(stack).sType$Default()
                    .pLayer(PointerBuffer.create(layer, 1)), null, p), "vkCreateMetalSurfaceEXT");
            return p.get(0);
        }
    }

    private static long msgSend(long obj, String selector) {
        return JNI.invokePPP(obj, sel_getUid(selector), OBJC_MSG_SEND);
    }

    /** The GPU in use, for the log. */
    public String getDeviceName() {
        return mDeviceName;
    }

    // ------------------------------------------------------------------
    // Startup
    // ------------------------------------------------------------------

    private void createInstance() {
        try (MemoryStack stack = stackPush()) {
            Set<String> available = new HashSet<>();
            IntBuffer n = stack.mallocInt(1);
            check(vkEnumerateInstanceExtensionProperties((ByteBuffer) null, n, null), "vkEnumerateInstanceExtensionProperties");
            VkExtensionProperties.Buffer props = VkExtensionProperties.malloc(n.get(0), stack);
            check(vkEnumerateInstanceExtensionProperties((ByteBuffer) null, n, props), "vkEnumerateInstanceExtensionProperties");
            props.forEach(p -> available.add(p.extensionNameString()));

            List<String> exts = new ArrayList<>(List.of(VK_KHR_SURFACE_EXTENSION_NAME, AWTVK.getSurfaceExtensionName()));
            for (String e : exts) {
                if (!available.contains(e)) {
                    throw new IllegalStateException("Vulkan instance extension " + e + " is not available");
                }
            }
            int flags = 0;
            // MoltenVK is a "portability" implementation: it is only enumerated when asked for.
            if (available.contains("VK_KHR_portability_enumeration")) {
                exts.add("VK_KHR_portability_enumeration");
                flags |= 0x00000001; // VK_INSTANCE_CREATE_ENUMERATE_PORTABILITY_BIT_KHR
            }
            if (available.contains("VK_KHR_get_physical_device_properties2")) {
                exts.add("VK_KHR_get_physical_device_properties2");
            }
            PointerBuffer extNames = stack.mallocPointer(exts.size());
            exts.forEach(e -> extNames.put(stack.UTF8(e)));
            VkApplicationInfo app = VkApplicationInfo.calloc(stack).sType$Default()
                    .pApplicationName(stack.UTF8("SMEdit")).pEngineName(stack.UTF8("SMEdit"))
                    .apiVersion(VK_API_VERSION_1_0);
            VkInstanceCreateInfo ci = VkInstanceCreateInfo.calloc(stack).sType$Default()
                    .flags(flags).pApplicationInfo(app).ppEnabledExtensionNames(extNames.flip());
            PointerBuffer p = stack.mallocPointer(1);
            check(vkCreateInstance(ci, null, p), "vkCreateInstance");
            mInstance = new VkInstance(p.get(0), ci);
        }
    }

    private void pickPhysicalDevice() {
        try (MemoryStack stack = stackPush()) {
            IntBuffer n = stack.mallocInt(1);
            check(vkEnumeratePhysicalDevices(mInstance, n, null), "vkEnumeratePhysicalDevices");
            if (n.get(0) == 0) {
                throw new IllegalStateException("No Vulkan physical devices");
            }
            PointerBuffer devs = stack.mallocPointer(n.get(0));
            check(vkEnumeratePhysicalDevices(mInstance, n, devs), "vkEnumeratePhysicalDevices");
            List<String> rejected = new ArrayList<>();
            int bestScore = -1;
            for (int i = 0; i < devs.capacity(); i++) {
                VkPhysicalDevice d = new VkPhysicalDevice(devs.get(i), mInstance);
                VkPhysicalDeviceProperties props = VkPhysicalDeviceProperties.malloc(stack);
                vkGetPhysicalDeviceProperties(d, props);
                String name = props.deviceNameString();
                if (!deviceExtensions(d, stack).contains(VK_KHR_SWAPCHAIN_EXTENSION_NAME)) {
                    rejected.add(name + ": no " + VK_KHR_SWAPCHAIN_EXTENSION_NAME);
                    continue;
                }
                int family = graphicsPresentFamily(d, stack);
                if (family < 0) {
                    rejected.add(name + ": no queue family with graphics and present");
                    continue;
                }
                int score = switch (props.deviceType()) {
                    case VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU -> 1000;
                    case VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU -> 100;
                    default -> 10;
                };
                if (score > bestScore) {
                    bestScore = score;
                    mPhysical = d;
                    mQueueFamily = family;
                    mDeviceName = name;
                }
            }
            if (mPhysical == null) {
                throw new IllegalStateException("No usable Vulkan device (" + String.join("; ", rejected) + ")");
            }
            vkGetPhysicalDeviceMemoryProperties(mPhysical, mMemProps);
            VkPhysicalDeviceFeatures features = VkPhysicalDeviceFeatures.malloc(stack);
            vkGetPhysicalDeviceFeatures(mPhysical, features);
            mAnisotropy = features.samplerAnisotropy();
            VkPhysicalDeviceProperties props = VkPhysicalDeviceProperties.malloc(stack);
            vkGetPhysicalDeviceProperties(mPhysical, props);
            mMaxAnisotropy = Math.min(8f, props.limits().maxSamplerAnisotropy());
            if (props.limits().maxPushConstantsSize() < PUSH_SIZE) {
                throw new IllegalStateException(mDeviceName + " allows only " + props.limits().maxPushConstantsSize()
                        + " bytes of push constants; the viewport needs " + PUSH_SIZE);
            }
        }
    }

    private static Set<String> deviceExtensions(VkPhysicalDevice d, MemoryStack stack) {
        IntBuffer n = stack.mallocInt(1);
        vkEnumerateDeviceExtensionProperties(d, (ByteBuffer) null, n, null);
        VkExtensionProperties.Buffer props = VkExtensionProperties.malloc(n.get(0), stack);
        vkEnumerateDeviceExtensionProperties(d, (ByteBuffer) null, n, props);
        Set<String> out = new HashSet<>();
        props.forEach(p -> out.add(p.extensionNameString()));
        return out;
    }

    private int graphicsPresentFamily(VkPhysicalDevice d, MemoryStack stack) {
        IntBuffer n = stack.mallocInt(1);
        vkGetPhysicalDeviceQueueFamilyProperties(d, n, null);
        VkQueueFamilyProperties.Buffer families = VkQueueFamilyProperties.malloc(n.get(0), stack);
        vkGetPhysicalDeviceQueueFamilyProperties(d, n, families);
        IntBuffer supported = stack.mallocInt(1);
        for (int i = 0; i < families.capacity(); i++) {
            if ((families.get(i).queueFlags() & VK_QUEUE_GRAPHICS_BIT) == 0) {
                continue;
            }
            vkGetPhysicalDeviceSurfaceSupportKHR(d, i, mSurface, supported);
            if (supported.get(0) == VK_TRUE && AWTVK.checkSupport(d, i)) {
                return i;
            }
        }
        return -1;
    }

    private void createDevice() {
        try (MemoryStack stack = stackPush()) {
            List<String> exts = new ArrayList<>(List.of(VK_KHR_SWAPCHAIN_EXTENSION_NAME));
            // MoltenVK: must be enabled whenever the device advertises it.
            if (deviceExtensions(mPhysical, stack).contains("VK_KHR_portability_subset")) {
                exts.add("VK_KHR_portability_subset");
            }
            PointerBuffer extNames = stack.mallocPointer(exts.size());
            exts.forEach(e -> extNames.put(stack.UTF8(e)));
            VkDeviceQueueCreateInfo.Buffer queues = VkDeviceQueueCreateInfo.calloc(1, stack);
            queues.get(0).sType$Default().queueFamilyIndex(mQueueFamily).pQueuePriorities(stack.floats(1f));
            VkPhysicalDeviceFeatures features = VkPhysicalDeviceFeatures.calloc(stack).samplerAnisotropy(mAnisotropy);
            VkDeviceCreateInfo ci = VkDeviceCreateInfo.calloc(stack).sType$Default()
                    .pQueueCreateInfos(queues).ppEnabledExtensionNames(extNames.flip()).pEnabledFeatures(features);
            PointerBuffer p = stack.mallocPointer(1);
            check(vkCreateDevice(mPhysical, ci, null, p), "vkCreateDevice");
            mDevice = new VkDevice(p.get(0), mPhysical, ci);
            vkGetDeviceQueue(mDevice, mQueueFamily, 0, p);
            mQueue = new VkQueue(p.get(0), mDevice);
        }
    }

    private void createRenderPassAndPipelineLayout() {
        try (MemoryStack stack = stackPush()) {
            // Surface format: plain UNORM like GL's default framebuffer (no sRGB encode).
            IntBuffer n = stack.mallocInt(1);
            vkGetPhysicalDeviceSurfaceFormatsKHR(mPhysical, mSurface, n, null);
            VkSurfaceFormatKHR.Buffer formats = VkSurfaceFormatKHR.malloc(n.get(0), stack);
            vkGetPhysicalDeviceSurfaceFormatsKHR(mPhysical, mSurface, n, formats);
            if (formats.capacity() == 0) {
                throw new IllegalStateException("Vulkan surface reports no formats");
            }
            mColorFormat = formats.get(0).format();
            mColorSpace = formats.get(0).colorSpace();
            for (VkSurfaceFormatKHR f : formats) {
                if (f.format() == VK_FORMAT_B8G8R8A8_UNORM || f.format() == VK_FORMAT_R8G8B8A8_UNORM) {
                    mColorFormat = f.format();
                    mColorSpace = f.colorSpace();
                    break;
                }
            }
            if (mColorFormat == VK_FORMAT_UNDEFINED) {
                mColorFormat = VK_FORMAT_B8G8R8A8_UNORM;
            }
            mDepthFormat = VK_FORMAT_UNDEFINED;
            VkFormatProperties fp = VkFormatProperties.malloc(stack);
            for (int f : new int[]{VK_FORMAT_D32_SFLOAT, VK_FORMAT_D24_UNORM_S8_UINT, VK_FORMAT_D16_UNORM}) {
                vkGetPhysicalDeviceFormatProperties(mPhysical, f, fp);
                if ((fp.optimalTilingFeatures() & VK_FORMAT_FEATURE_DEPTH_STENCIL_ATTACHMENT_BIT) != 0) {
                    mDepthFormat = f;
                    break;
                }
            }
            if (mDepthFormat == VK_FORMAT_UNDEFINED) {
                throw new IllegalStateException("No supported Vulkan depth format");
            }

            VkAttachmentDescription.Buffer att = VkAttachmentDescription.calloc(2, stack);
            att.get(0).format(mColorFormat).samples(VK_SAMPLE_COUNT_1_BIT)
                    .loadOp(VK_ATTACHMENT_LOAD_OP_CLEAR).storeOp(VK_ATTACHMENT_STORE_OP_STORE)
                    .stencilLoadOp(VK_ATTACHMENT_LOAD_OP_DONT_CARE).stencilStoreOp(VK_ATTACHMENT_STORE_OP_DONT_CARE)
                    .initialLayout(VK_IMAGE_LAYOUT_UNDEFINED).finalLayout(VK_IMAGE_LAYOUT_PRESENT_SRC_KHR);
            att.get(1).format(mDepthFormat).samples(VK_SAMPLE_COUNT_1_BIT)
                    .loadOp(VK_ATTACHMENT_LOAD_OP_CLEAR).storeOp(VK_ATTACHMENT_STORE_OP_DONT_CARE)
                    .stencilLoadOp(VK_ATTACHMENT_LOAD_OP_DONT_CARE).stencilStoreOp(VK_ATTACHMENT_STORE_OP_DONT_CARE)
                    .initialLayout(VK_IMAGE_LAYOUT_UNDEFINED).finalLayout(VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL);
            VkAttachmentReference.Buffer colorRef = VkAttachmentReference.calloc(1, stack);
            colorRef.get(0).attachment(0).layout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
            VkAttachmentReference depthRef = VkAttachmentReference.calloc(stack)
                    .attachment(1).layout(VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL);
            VkSubpassDescription.Buffer subpass = VkSubpassDescription.calloc(1, stack);
            subpass.get(0).pipelineBindPoint(VK_PIPELINE_BIND_POINT_GRAPHICS).colorAttachmentCount(1)
                    .pColorAttachments(colorRef).pDepthStencilAttachment(depthRef);
            int stages = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT | VK_PIPELINE_STAGE_EARLY_FRAGMENT_TESTS_BIT;
            VkSubpassDependency.Buffer dep = VkSubpassDependency.calloc(1, stack);
            dep.get(0).srcSubpass(VK_SUBPASS_EXTERNAL).dstSubpass(0).srcStageMask(stages).dstStageMask(stages)
                    .dstAccessMask(VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT | VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT);
            VkRenderPassCreateInfo rp = VkRenderPassCreateInfo.calloc(stack).sType$Default()
                    .pAttachments(att).pSubpasses(subpass).pDependencies(dep);
            LongBuffer h = stack.mallocLong(1);
            check(vkCreateRenderPass(mDevice, rp, null, h), "vkCreateRenderPass");
            mRenderPass = h.get(0);

            VkDescriptorSetLayoutBinding.Buffer binding = VkDescriptorSetLayoutBinding.calloc(1, stack);
            binding.get(0).binding(0).descriptorType(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                    .descriptorCount(1).stageFlags(VK_SHADER_STAGE_FRAGMENT_BIT);
            check(vkCreateDescriptorSetLayout(mDevice, VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default()
                    .pBindings(binding), null, h), "vkCreateDescriptorSetLayout");
            mSetLayout = h.get(0);
            // Set 1: the shadow map, bound for every draw.
            check(vkCreateDescriptorSetLayout(mDevice, VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default()
                    .pBindings(binding), null, h), "vkCreateDescriptorSetLayout");
            mShadowSetLayout = h.get(0);
            VkPushConstantRange.Buffer push = VkPushConstantRange.calloc(1, stack);
            push.get(0).stageFlags(PUSH_STAGES).offset(0).size(PUSH_SIZE);
            check(vkCreatePipelineLayout(mDevice, VkPipelineLayoutCreateInfo.calloc(stack).sType$Default()
                    .pSetLayouts(stack.longs(mSetLayout, mShadowSetLayout)).pPushConstantRanges(push), null, h),
                    "vkCreatePipelineLayout");
            mPipelineLayout = h.get(0);
            mVertModule = shaderModule("viewport.vert.spv");
            mFragModule = shaderModule("viewport.frag.spv");
            mShadowVertModule = shaderModule("shadow.vert.spv");

            VkSamplerCreateInfo si = VkSamplerCreateInfo.calloc(stack).sType$Default()
                    .magFilter(VK_FILTER_LINEAR).minFilter(VK_FILTER_LINEAR).mipmapMode(VK_SAMPLER_MIPMAP_MODE_LINEAR)
                    .addressModeU(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE).addressModeV(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE)
                    .addressModeW(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE)
                    .anisotropyEnable(mAnisotropy).maxAnisotropy(mAnisotropy ? mMaxAnisotropy : 1f)
                    .minLod(0).maxLod(MIP_LEVELS - 1);
            check(vkCreateSampler(mDevice, si, null, h), "vkCreateSampler");
            mSampler = h.get(0);
            VkDescriptorPoolSize.Buffer sizes = VkDescriptorPoolSize.calloc(1, stack);
            sizes.get(0).type(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).descriptorCount(MAX_TEXTURES + 1);
            check(vkCreateDescriptorPool(mDevice, VkDescriptorPoolCreateInfo.calloc(stack).sType$Default()
                    .flags(VK_DESCRIPTOR_POOL_CREATE_FREE_DESCRIPTOR_SET_BIT)
                    .maxSets(MAX_TEXTURES + 1).pPoolSizes(sizes), null, h), "vkCreateDescriptorPool");
            mDescriptorPool = h.get(0);
            createShadowObjects(stack);
        }
    }

    private long shaderModule(String name) {
        byte[] code;
        try (InputStream in = VulkanRenderDevice.class.getResourceAsStream("/smc/smedit/shaders/" + name)) {
            if (in == null) {
                throw new IllegalStateException("Missing shader resource " + name);
            }
            code = in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException("Could not read shader " + name, e);
        }
        try (MemoryStack stack = stackPush()) {
            ByteBuffer buf = stack.malloc(code.length).put(code).flip();
            LongBuffer h = stack.mallocLong(1);
            check(vkCreateShaderModule(mDevice, VkShaderModuleCreateInfo.calloc(stack).sType$Default().pCode(buf), null, h),
                    "vkCreateShaderModule");
            return h.get(0);
        }
    }

    private void createCommandsAndSync() {
        try (MemoryStack stack = stackPush()) {
            LongBuffer h = stack.mallocLong(1);
            check(vkCreateCommandPool(mDevice, VkCommandPoolCreateInfo.calloc(stack).sType$Default()
                    .flags(VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT).queueFamilyIndex(mQueueFamily), null, h),
                    "vkCreateCommandPool");
            mCommandPool = h.get(0);
            PointerBuffer cbs = stack.mallocPointer(FRAMES_IN_FLIGHT);
            check(vkAllocateCommandBuffers(mDevice, VkCommandBufferAllocateInfo.calloc(stack).sType$Default()
                    .commandPool(mCommandPool).level(VK_COMMAND_BUFFER_LEVEL_PRIMARY)
                    .commandBufferCount(FRAMES_IN_FLIGHT), cbs), "vkAllocateCommandBuffers");
            for (int i = 0; i < FRAMES_IN_FLIGHT; i++) {
                mCommands[i] = new VkCommandBuffer(cbs.get(i), mDevice);
                check(vkCreateFence(mDevice, VkFenceCreateInfo.calloc(stack).sType$Default()
                        .flags(VK_FENCE_CREATE_SIGNALED_BIT), null, h), "vkCreateFence");
                mFences[i] = h.get(0);
                mAcquired[i] = semaphore(stack);
            }
        }
    }

    private long semaphore(MemoryStack stack) {
        LongBuffer h = stack.mallocLong(1);
        check(vkCreateSemaphore(mDevice, VkSemaphoreCreateInfo.calloc(stack).sType$Default(), null, h), "vkCreateSemaphore");
        return h.get(0);
    }

    // ------------------------------------------------------------------
    // Swapchain
    // ------------------------------------------------------------------

    /** (Re)builds the swapchain at the canvas size. False when the surface has no area. */
    private boolean createSwapchain() {
        check(vkDeviceWaitIdle(mDevice), "vkDeviceWaitIdle");
        destroySwapchainResources();
        try (MemoryStack stack = stackPush()) {
            VkSurfaceCapabilitiesKHR caps = VkSurfaceCapabilitiesKHR.malloc(stack);
            check(vkGetPhysicalDeviceSurfaceCapabilitiesKHR(mPhysical, mSurface, caps), "vkGetPhysicalDeviceSurfaceCapabilitiesKHR");
            int w = caps.currentExtent().width();
            int h = caps.currentExtent().height();
            if (w == 0xFFFFFFFF) {
                w = Math.clamp(mWantW, caps.minImageExtent().width(), caps.maxImageExtent().width());
                h = Math.clamp(mWantH, caps.minImageExtent().height(), caps.maxImageExtent().height());
            }
            if (w <= 0 || h <= 0) {
                return false;
            }
            int images = caps.minImageCount() + 1;
            if (caps.maxImageCount() > 0) {
                images = Math.min(images, caps.maxImageCount());
            }
            int alpha = VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR;
            if ((caps.supportedCompositeAlpha() & alpha) == 0) {
                alpha = Integer.lowestOneBit(caps.supportedCompositeAlpha());
            }
            long old = mSwapchain;
            VkSwapchainCreateInfoKHR ci = VkSwapchainCreateInfoKHR.calloc(stack).sType$Default()
                    .surface(mSurface).minImageCount(images).imageFormat(mColorFormat).imageColorSpace(mColorSpace)
                    .imageArrayLayers(1).imageUsage(VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT)
                    .imageSharingMode(VK_SHARING_MODE_EXCLUSIVE).preTransform(caps.currentTransform())
                    .compositeAlpha(alpha).presentMode(VK_PRESENT_MODE_FIFO_KHR).clipped(true).oldSwapchain(old);
            ci.imageExtent().width(w).height(h);
            LongBuffer p = stack.mallocLong(1);
            check(vkCreateSwapchainKHR(mDevice, ci, null, p), "vkCreateSwapchainKHR");
            mSwapchain = p.get(0);
            if (old != VK_NULL_HANDLE) {
                vkDestroySwapchainKHR(mDevice, old, null);
            }
            mExtentW = w;
            mExtentH = h;

            IntBuffer n = stack.mallocInt(1);
            check(vkGetSwapchainImagesKHR(mDevice, mSwapchain, n, null), "vkGetSwapchainImagesKHR");
            LongBuffer imgs = stack.mallocLong(n.get(0));
            check(vkGetSwapchainImagesKHR(mDevice, mSwapchain, n, imgs), "vkGetSwapchainImagesKHR");
            mDepth = image(w, h, 1, mDepthFormat, VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT, VK_IMAGE_ASPECT_DEPTH_BIT);
            int count = imgs.capacity();
            mImageViews = new long[count];
            mFramebuffers = new long[count];
            mRendered = new long[count];
            for (int i = 0; i < count; i++) {
                mImageViews[i] = imageView(imgs.get(i), mColorFormat, VK_IMAGE_ASPECT_COLOR_BIT, 1);
                check(vkCreateFramebuffer(mDevice, VkFramebufferCreateInfo.calloc(stack).sType$Default()
                        .renderPass(mRenderPass).pAttachments(stack.longs(mImageViews[i], mDepth.view()))
                        .width(w).height(h).layers(1), null, p), "vkCreateFramebuffer");
                mFramebuffers[i] = p.get(0);
                mRendered[i] = semaphore(stack);
            }
            mStale = false;
            return true;
        }
    }

    private void destroySwapchainResources() {
        for (long fb : mFramebuffers) {
            vkDestroyFramebuffer(mDevice, fb, null);
        }
        for (long v : mImageViews) {
            vkDestroyImageView(mDevice, v, null);
        }
        for (long s : mRendered) {
            vkDestroySemaphore(mDevice, s, null);
        }
        mFramebuffers = new long[0];
        mImageViews = new long[0];
        mRendered = new long[0];
        if (mDepth != null) {
            destroy(mDepth);
            mDepth = null;
        }
    }

    // ------------------------------------------------------------------
    // Frame
    // ------------------------------------------------------------------

    @Override
    public boolean beginFrame(int width, int height, Color4f clear) {
        if (width <= 0 || height <= 0) {
            return false;
        }
        if (mShadowFrame != null) {
            ensureShadowMap(mShadowFrame.size());
        }
        if (mCapture != null) {
            return beginCaptureFrame(clear);
        }
        if (width != mWantW || height != mWantH) {
            mWantW = width;
            mWantH = height;
            mStale = true;
        }
        if ((mStale || mSwapchain == VK_NULL_HANDLE) && !createSwapchain()) {
            return false;
        }
        try (MemoryStack stack = stackPush()) {
            check(vkWaitForFences(mDevice, mFences[mFrame], true, Long.MAX_VALUE), "vkWaitForFences");
            for (Runnable r : mDeferred[mFrame]) {
                r.run();
            }
            mDeferred[mFrame].clear();
            IntBuffer idx = stack.mallocInt(1);
            int r = vkAcquireNextImageKHR(mDevice, mSwapchain, Long.MAX_VALUE, mAcquired[mFrame], VK_NULL_HANDLE, idx);
            if (r == VK_ERROR_OUT_OF_DATE_KHR) {
                mStale = true;
                return false;
            }
            if (r == VK_SUBOPTIMAL_KHR) {
                mStale = true; // still usable: draw this frame, rebuild after presenting
            } else {
                check(r, "vkAcquireNextImageKHR");
            }
            mImage = idx.get(0);
            check(vkResetFences(mDevice, mFences[mFrame]), "vkResetFences");
            mCmd = mCommands[mFrame];
            check(vkResetCommandBuffer(mCmd, 0), "vkResetCommandBuffer");
            check(vkBeginCommandBuffer(mCmd, VkCommandBufferBeginInfo.calloc(stack).sType$Default()
                    .flags(VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT)), "vkBeginCommandBuffer");
            recordShadowPass();
            VkClearValue.Buffer clears = VkClearValue.calloc(2, stack);
            clears.get(0).color().float32(0, clear.x).float32(1, clear.y).float32(2, clear.z).float32(3, clear.w);
            clears.get(1).depthStencil().depth(1f);
            VkRenderPassBeginInfo rp = VkRenderPassBeginInfo.calloc(stack).sType$Default()
                    .renderPass(mRenderPass).framebuffer(mFramebuffers[mImage]).pClearValues(clears);
            rp.renderArea().extent().width(mExtentW).height(mExtentH);
            vkCmdBeginRenderPass(mCmd, rp, VK_SUBPASS_CONTENTS_INLINE);
            VkViewport.Buffer vp = VkViewport.calloc(1, stack);
            vp.get(0).width(mExtentW).height(mExtentH).minDepth(0f).maxDepth(1f);
            vkCmdSetViewport(mCmd, 0, vp);
            VkRect2D.Buffer scissor = VkRect2D.calloc(1, stack);
            scissor.get(0).extent().width(mExtentW).height(mExtentH);
            vkCmdSetScissor(mCmd, 0, scissor);
            mBoundPipeline = VK_NULL_HANDLE;
            return true;
        }
    }

    /** The canvas/target sizes last logged for a split frame. */
    private long mLoggedRegionSizes;

    @Override
    public void region(int x, int y, int width, int height, int canvasW, int canvasH, Color4f clear) {
        // Map onto the target being drawn: the swapchain takes the surface's own
        // extent, which needn't be the canvas size times the AWT scale.
        int fw = mCapture != null ? mCapture.w() : mExtentW;
        int fh = mCapture != null ? mCapture.h() : mExtentH;
        float sx = fw / (float) canvasW;
        float sy = fh / (float) canvasH;
        long sizes = ((long) canvasW << 48) | ((long) canvasH << 32) | ((long) fw << 16) | fh;
        if (sizes != mLoggedRegionSizes) {
            mLoggedRegionSizes = sizes;
            LOG.info("Split viewport: canvas " + canvasW + "x" + canvasH + ", target " + fw + "x" + fh);
        }
        int x0 = Math.max(0, Math.min(Math.round(x * sx), fw - 1));
        int y0 = Math.max(0, Math.min(Math.round(y * sy), fh - 1));
        int w = Math.max(1, Math.min(Math.round((x + width) * sx), fw) - x0);
        int h = Math.max(1, Math.min(Math.round((y + height) * sy), fh) - y0);
        try (MemoryStack stack = stackPush()) {
            VkClearAttachment.Buffer att = VkClearAttachment.calloc(2, stack);
            att.get(0).aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).colorAttachment(0).clearValue().color()
                    .float32(0, clear.x).float32(1, clear.y).float32(2, clear.z).float32(3, clear.w);
            att.get(1).aspectMask(VK_IMAGE_ASPECT_DEPTH_BIT).clearValue().depthStencil().depth(1f);
            VkClearRect.Buffer rect = VkClearRect.calloc(1, stack);
            rect.get(0).baseArrayLayer(0).layerCount(1);
            rect.get(0).rect().offset().set(x0, y0);
            rect.get(0).rect().extent().set(w, h);
            vkCmdClearAttachments(mCmd, att, rect);
            VkViewport.Buffer vp = VkViewport.calloc(1, stack);
            vp.get(0).x(x0).y(y0).width(w).height(h).minDepth(0f).maxDepth(1f);
            vkCmdSetViewport(mCmd, 0, vp);
            VkRect2D.Buffer scissor = VkRect2D.calloc(1, stack);
            scissor.get(0).offset().set(x0, y0);
            scissor.get(0).extent().set(w, h);
            vkCmdSetScissor(mCmd, 0, scissor);
        }
    }

    @Override
    public void draw(JGLObj obj, Matrix4f mvp, Matrix4f modelView, Shading shading) {
        Mesh m = mMeshes.get(obj);
        if (m == null) {
            return;
        }
        long pipeline = pipeline(m.lines(), MeshData.blend(obj), MeshData.depthTest(obj));
        if (pipeline != mBoundPipeline) {
            vkCmdBindPipeline(mCmd, VK_PIPELINE_BIND_POINT_GRAPHICS, pipeline);
            mBoundPipeline = pipeline;
        }
        try (MemoryStack stack = stackPush()) {
            vkCmdBindDescriptorSets(mCmd, VK_PIPELINE_BIND_POINT_GRAPHICS, mPipelineLayout, 0,
                    stack.longs(texture(MeshData.textureId(obj)).set(), mShadowSet), null);
            ByteBuffer push = stack.calloc(PUSH_SIZE);
            new Matrix4f(GL_TO_VK).mul(mvp).get(0, push);
            float[] t = MeshData.tint(obj);
            push.putFloat(PUSH_TINT, t[0]).putFloat(PUSH_TINT + 4, t[1]).putFloat(PUSH_TINT + 8, t[2])
                    .putFloat(PUSH_TINT + 12, t[3]);
            float[] l = shading.params(obj, m.lines(), modelView, mShade);
            for (int i = 0; i < Shading.FLOATS; i++) {
                push.putFloat(PUSH_SHADING + i * 4, l[i]);
            }
            if (l[12] > 0f) {
                shading.shadowMatrix(modelView, true, mShadowMat).get(PUSH_SHADOW_MAT, push);
            }
            vkCmdPushConstants(mCmd, mPipelineLayout, PUSH_STAGES, 0, push);
            vkCmdBindVertexBuffers(mCmd, 0, stack.longs(m.vertices().buffer()), stack.longs(0));
        }
        vkCmdBindIndexBuffer(mCmd, m.indices().buffer(), 0, VK_INDEX_TYPE_UINT32);
        vkCmdDrawIndexed(mCmd, m.count(), 1, 0, 0, 0);
    }

    @Override
    public void endFrame() {
        if (mCapture != null) {
            endCaptureFrame();
            return;
        }
        vkCmdEndRenderPass(mCmd);
        check(vkEndCommandBuffer(mCmd), "vkEndCommandBuffer");
        try (MemoryStack stack = stackPush()) {
            VkSubmitInfo submit = VkSubmitInfo.calloc(stack).sType$Default()
                    .waitSemaphoreCount(1).pWaitSemaphores(stack.longs(mAcquired[mFrame]))
                    .pWaitDstStageMask(stack.ints(VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT))
                    .pCommandBuffers(stack.pointers(mCmd)).pSignalSemaphores(stack.longs(mRendered[mImage]));
            check(vkQueueSubmit(mQueue, submit, mFences[mFrame]), "vkQueueSubmit");
            VkPresentInfoKHR present = VkPresentInfoKHR.calloc(stack).sType$Default()
                    .pWaitSemaphores(stack.longs(mRendered[mImage])).swapchainCount(1)
                    .pSwapchains(stack.longs(mSwapchain)).pImageIndices(stack.ints(mImage));
            int r = vkQueuePresentKHR(mQueue, present);
            if (r == VK_ERROR_OUT_OF_DATE_KHR || r == VK_SUBOPTIMAL_KHR) {
                mStale = true;
            } else {
                check(r, "vkQueuePresentKHR");
            }
        }
        if (mMetalLayer != NULL) {
            // The render thread has no run loop, so the implicit Core Animation
            // transaction MoltenVK opens on the layer would never commit, and the
            // viewport shows nothing. Commit it every frame.
            MacOSX.caFlush();
        }
        mMeshes.endFrame();
        mCmd = null;
        mFrame = (mFrame + 1) % FRAMES_IN_FLIGHT;
    }

    @Override
    public void setShadows(ShadowMap.Frame frame) {
        mShadowFrame = frame;
    }

    // ------------------------------------------------------------------
    // Shadow map
    // ------------------------------------------------------------------

    /** The shadow map's format, comparison sampler, render pass and depth-only pipeline. */
    private void createShadowObjects(MemoryStack stack) {
        VkFormatProperties fp = VkFormatProperties.malloc(stack);
        int need = VK_FORMAT_FEATURE_DEPTH_STENCIL_ATTACHMENT_BIT | VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT;
        for (int f : new int[]{VK_FORMAT_D32_SFLOAT, VK_FORMAT_D16_UNORM}) {
            vkGetPhysicalDeviceFormatProperties(mPhysical, f, fp);
            if ((fp.optimalTilingFeatures() & need) == need) {
                mShadowFormat = f;
                mShadowLinear = (fp.optimalTilingFeatures() & VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT) != 0;
                break;
            }
        }
        if (mShadowFormat == VK_FORMAT_UNDEFINED) {
            throw new IllegalStateException("No Vulkan depth format that can be sampled (for shadows)");
        }
        LongBuffer h = stack.mallocLong(1);
        int filter = mShadowLinear ? VK_FILTER_LINEAR : VK_FILTER_NEAREST;
        // Hardware depth compare; outside the map is white (depth 1), so it counts as lit.
        check(vkCreateSampler(mDevice, VkSamplerCreateInfo.calloc(stack).sType$Default()
                .magFilter(filter).minFilter(filter).mipmapMode(VK_SAMPLER_MIPMAP_MODE_NEAREST)
                .addressModeU(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_BORDER).addressModeV(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_BORDER)
                .addressModeW(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_BORDER).borderColor(VK_BORDER_COLOR_FLOAT_OPAQUE_WHITE)
                .compareEnable(true).compareOp(VK_COMPARE_OP_LESS_OR_EQUAL).minLod(0).maxLod(0), null, h),
                "vkCreateSampler");
        mShadowSampler = h.get(0);

        VkAttachmentDescription.Buffer att = VkAttachmentDescription.calloc(1, stack);
        att.get(0).format(mShadowFormat).samples(VK_SAMPLE_COUNT_1_BIT)
                .loadOp(VK_ATTACHMENT_LOAD_OP_CLEAR).storeOp(VK_ATTACHMENT_STORE_OP_STORE)
                .stencilLoadOp(VK_ATTACHMENT_LOAD_OP_DONT_CARE).stencilStoreOp(VK_ATTACHMENT_STORE_OP_DONT_CARE)
                .initialLayout(VK_IMAGE_LAYOUT_UNDEFINED).finalLayout(VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
        VkAttachmentReference depthRef = VkAttachmentReference.calloc(stack)
                .attachment(0).layout(VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL);
        VkSubpassDescription.Buffer subpass = VkSubpassDescription.calloc(1, stack);
        subpass.get(0).pipelineBindPoint(VK_PIPELINE_BIND_POINT_GRAPHICS).pDepthStencilAttachment(depthRef);
        int tests = VK_PIPELINE_STAGE_EARLY_FRAGMENT_TESTS_BIT | VK_PIPELINE_STAGE_LATE_FRAGMENT_TESTS_BIT;
        VkSubpassDependency.Buffer dep = VkSubpassDependency.calloc(2, stack);
        // The previous frame's main pass must be done reading the map before it's redrawn...
        dep.get(0).srcSubpass(VK_SUBPASS_EXTERNAL).dstSubpass(0)
                .srcStageMask(VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT).dstStageMask(tests)
                .srcAccessMask(0).dstAccessMask(VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_READ_BIT
                        | VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT);
        // ...and this frame's main pass reads it only once it's written.
        dep.get(1).srcSubpass(0).dstSubpass(VK_SUBPASS_EXTERNAL)
                .srcStageMask(VK_PIPELINE_STAGE_LATE_FRAGMENT_TESTS_BIT).dstStageMask(VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT)
                .srcAccessMask(VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT).dstAccessMask(VK_ACCESS_SHADER_READ_BIT);
        check(vkCreateRenderPass(mDevice, VkRenderPassCreateInfo.calloc(stack).sType$Default()
                .pAttachments(att).pSubpasses(subpass).pDependencies(dep), null, h), "vkCreateRenderPass");
        mShadowRenderPass = h.get(0);

        VkPipelineShaderStageCreateInfo.Buffer stages = VkPipelineShaderStageCreateInfo.calloc(1, stack);
        stages.get(0).sType$Default().stage(VK_SHADER_STAGE_VERTEX_BIT).module(mShadowVertModule).pName(stack.UTF8("main"));
        VkVertexInputBindingDescription.Buffer bind = VkVertexInputBindingDescription.calloc(1, stack);
        bind.get(0).binding(0).stride(VERTEX_STRIDE).inputRate(VK_VERTEX_INPUT_RATE_VERTEX);
        VkVertexInputAttributeDescription.Buffer attrs = VkVertexInputAttributeDescription.calloc(1, stack);
        attrs.get(0).location(0).binding(0).format(VK_FORMAT_R32G32B32_SFLOAT).offset(0);
        VkGraphicsPipelineCreateInfo.Buffer ci = VkGraphicsPipelineCreateInfo.calloc(1, stack);
        ci.get(0).sType$Default().pStages(stages)
                .pVertexInputState(VkPipelineVertexInputStateCreateInfo.calloc(stack).sType$Default()
                        .pVertexBindingDescriptions(bind).pVertexAttributeDescriptions(attrs))
                .pInputAssemblyState(VkPipelineInputAssemblyStateCreateInfo.calloc(stack).sType$Default()
                        .topology(VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST))
                .pViewportState(VkPipelineViewportStateCreateInfo.calloc(stack).sType$Default()
                        .viewportCount(1).scissorCount(1))
                // Slope-scaled bias on top of the lookup's normal offset, against self-shadowing acne.
                .pRasterizationState(VkPipelineRasterizationStateCreateInfo.calloc(stack).sType$Default()
                        .polygonMode(VK_POLYGON_MODE_FILL).cullMode(VK_CULL_MODE_NONE)
                        .frontFace(VK_FRONT_FACE_COUNTER_CLOCKWISE).lineWidth(1f)
                        .depthBiasEnable(true).depthBiasConstantFactor(2f).depthBiasSlopeFactor(1.5f))
                .pMultisampleState(VkPipelineMultisampleStateCreateInfo.calloc(stack).sType$Default()
                        .rasterizationSamples(VK_SAMPLE_COUNT_1_BIT))
                .pDepthStencilState(VkPipelineDepthStencilStateCreateInfo.calloc(stack).sType$Default()
                        .depthTestEnable(true).depthWriteEnable(true).depthCompareOp(VK_COMPARE_OP_LESS_OR_EQUAL))
                .pColorBlendState(VkPipelineColorBlendStateCreateInfo.calloc(stack).sType$Default())
                .pDynamicState(VkPipelineDynamicStateCreateInfo.calloc(stack).sType$Default()
                        .pDynamicStates(stack.ints(VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR)))
                .layout(mPipelineLayout).renderPass(mShadowRenderPass).subpass(0);
        check(vkCreateGraphicsPipelines(mDevice, VK_NULL_HANDLE, ci, null, h), "vkCreateGraphicsPipelines");
        mShadowPipeline = h.get(0);

        check(vkAllocateDescriptorSets(mDevice, VkDescriptorSetAllocateInfo.calloc(stack).sType$Default()
                .descriptorPool(mDescriptorPool).pSetLayouts(stack.longs(mShadowSetLayout)), h), "vkAllocateDescriptorSets");
        mShadowSet = h.get(0);
    }

    /**
     * (Re)creates the shadow image at {@code size} square, left readable (as if
     * cleared to "far") so it can be sampled before it's first drawn. Waits for
     * the GPU when replacing one: only on a quality change.
     */
    private void ensureShadowMap(int size) {
        if (size == mShadowSize && mShadowImage != null) {
            return;
        }
        vkDeviceWaitIdle(mDevice);
        if (mShadowImage != null) {
            vkDestroyFramebuffer(mDevice, mShadowFramebuffer, null);
            destroy(mShadowImage);
        }
        mShadowSize = size;
        mShadowImage = image(size, size, 1, mShadowFormat,
                VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT, VK_IMAGE_ASPECT_DEPTH_BIT);
        try (MemoryStack stack = stackPush()) {
            LongBuffer h = stack.mallocLong(1);
            check(vkCreateFramebuffer(mDevice, VkFramebufferCreateInfo.calloc(stack).sType$Default()
                    .renderPass(mShadowRenderPass).pAttachments(stack.longs(mShadowImage.view()))
                    .width(size).height(size).layers(1), null, h), "vkCreateFramebuffer");
            mShadowFramebuffer = h.get(0);

            // Clear to 1 and leave it shader-readable.
            PointerBuffer p = stack.mallocPointer(1);
            check(vkAllocateCommandBuffers(mDevice, VkCommandBufferAllocateInfo.calloc(stack).sType$Default()
                    .commandPool(mCommandPool).level(VK_COMMAND_BUFFER_LEVEL_PRIMARY).commandBufferCount(1), p),
                    "vkAllocateCommandBuffers");
            VkCommandBuffer cb = new VkCommandBuffer(p.get(0), mDevice);
            check(vkBeginCommandBuffer(cb, VkCommandBufferBeginInfo.calloc(stack).sType$Default()
                    .flags(VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT)), "vkBeginCommandBuffer");
            depthBarrier(cb, mShadowImage.image(), VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                    0, VK_ACCESS_TRANSFER_WRITE_BIT, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT);
            VkImageSubresourceRange.Buffer range = VkImageSubresourceRange.calloc(1, stack);
            range.get(0).aspectMask(VK_IMAGE_ASPECT_DEPTH_BIT).levelCount(1).layerCount(1);
            vkCmdClearDepthStencilImage(cb, mShadowImage.image(), VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                    VkClearDepthStencilValue.calloc(stack).depth(1f), range);
            depthBarrier(cb, mShadowImage.image(), VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                    VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, VK_ACCESS_TRANSFER_WRITE_BIT, VK_ACCESS_SHADER_READ_BIT,
                    VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT);
            check(vkEndCommandBuffer(cb), "vkEndCommandBuffer");
            check(vkQueueSubmit(mQueue, VkSubmitInfo.calloc(stack).sType$Default().pCommandBuffers(stack.pointers(cb)),
                    VK_NULL_HANDLE), "vkQueueSubmit");
            check(vkQueueWaitIdle(mQueue), "vkQueueWaitIdle");
            vkFreeCommandBuffers(mDevice, mCommandPool, cb);

            VkDescriptorImageInfo.Buffer info = VkDescriptorImageInfo.calloc(1, stack);
            info.get(0).sampler(mShadowSampler).imageView(mShadowImage.view())
                    .imageLayout(VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
            VkWriteDescriptorSet.Buffer write = VkWriteDescriptorSet.calloc(1, stack);
            write.get(0).sType$Default().dstSet(mShadowSet).dstBinding(0).descriptorCount(1)
                    .descriptorType(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).pImageInfo(info);
            vkUpdateDescriptorSets(mDevice, write, null);
        }
    }

    /** Records this frame's shadow pass into {@link #mCmd}, before the main render pass, if there is one. */
    private void recordShadowPass() {
        ShadowMap.Frame frame = mShadowFrame;
        if (frame == null || frame.size() != mShadowSize) {
            return;
        }
        try (MemoryStack stack = stackPush()) {
            VkClearValue.Buffer clears = VkClearValue.calloc(1, stack);
            clears.get(0).depthStencil().depth(1f);
            VkRenderPassBeginInfo rp = VkRenderPassBeginInfo.calloc(stack).sType$Default()
                    .renderPass(mShadowRenderPass).framebuffer(mShadowFramebuffer).pClearValues(clears);
            rp.renderArea().extent().width(mShadowSize).height(mShadowSize);
            vkCmdBeginRenderPass(mCmd, rp, VK_SUBPASS_CONTENTS_INLINE);
            VkViewport.Buffer vp = VkViewport.calloc(1, stack);
            vp.get(0).width(mShadowSize).height(mShadowSize).minDepth(0f).maxDepth(1f);
            vkCmdSetViewport(mCmd, 0, vp);
            VkRect2D.Buffer scissor = VkRect2D.calloc(1, stack);
            scissor.get(0).extent().width(mShadowSize).height(mShadowSize);
            vkCmdSetScissor(mCmd, 0, scissor);
            vkCmdBindPipeline(mCmd, VK_PIPELINE_BIND_POINT_GRAPHICS, mShadowPipeline);
            ByteBuffer push = stack.calloc(64);
            Matrix4f mvp = new Matrix4f();
            for (ShadowMap.Caster c : frame.casters()) {
                synchronized (c.obj()) {
                    Mesh m = mMeshes.get(c.obj());
                    if (m == null || m.lines()) {
                        continue;
                    }
                    GL_TO_VK.mul(c.lightMvp(), mvp).get(0, push);
                    vkCmdPushConstants(mCmd, mPipelineLayout, PUSH_STAGES, 0, push);
                    vkCmdBindVertexBuffers(mCmd, 0, stack.longs(m.vertices().buffer()), stack.longs(0));
                    vkCmdBindIndexBuffer(mCmd, m.indices().buffer(), 0, VK_INDEX_TYPE_UINT32);
                    vkCmdDrawIndexed(mCmd, m.count(), 1, 0, 0, 0);
                }
            }
            vkCmdEndRenderPass(mCmd);
        }
    }

    private static void depthBarrier(VkCommandBuffer cb, long image, int from, int to,
            int srcAccess, int dstAccess, int srcStage, int dstStage) {
        try (MemoryStack stack = stackPush()) {
            VkImageMemoryBarrier.Buffer b = VkImageMemoryBarrier.calloc(1, stack);
            b.get(0).sType$Default().oldLayout(from).newLayout(to).srcAccessMask(srcAccess).dstAccessMask(dstAccess)
                    .srcQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED).dstQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED)
                    .image(image).subresourceRange().aspectMask(VK_IMAGE_ASPECT_DEPTH_BIT).levelCount(1).layerCount(1);
            vkCmdPipelineBarrier(cb, srcStage, dstStage, 0, null, null, b);
        }
    }

    private long pipeline(boolean lines, boolean blend, boolean depth) {
        int key = (lines ? 1 : 0) | (blend ? 2 : 0) | (depth ? 4 : 0);
        Long p = mPipelines.get(key);
        if (p != null) {
            return p;
        }
        try (MemoryStack stack = stackPush()) {
            VkPipelineShaderStageCreateInfo.Buffer stages = VkPipelineShaderStageCreateInfo.calloc(2, stack);
            stages.get(0).sType$Default().stage(VK_SHADER_STAGE_VERTEX_BIT).module(mVertModule).pName(stack.UTF8("main"));
            stages.get(1).sType$Default().stage(VK_SHADER_STAGE_FRAGMENT_BIT).module(mFragModule).pName(stack.UTF8("main"));
            VkVertexInputBindingDescription.Buffer bind = VkVertexInputBindingDescription.calloc(1, stack);
            bind.get(0).binding(0).stride(VERTEX_STRIDE).inputRate(VK_VERTEX_INPUT_RATE_VERTEX);
            VkVertexInputAttributeDescription.Buffer attrs = VkVertexInputAttributeDescription.calloc(3, stack);
            attrs.get(0).location(0).binding(0).format(VK_FORMAT_R32G32B32_SFLOAT).offset(0);
            attrs.get(1).location(1).binding(0).format(VK_FORMAT_R32G32_SFLOAT).offset(12);
            attrs.get(2).location(2).binding(0).format(VK_FORMAT_R32G32B32A32_SFLOAT).offset(20);
            VkPipelineColorBlendAttachmentState.Buffer ba = VkPipelineColorBlendAttachmentState.calloc(1, stack);
            ba.get(0).colorWriteMask(0xF).blendEnable(blend)
                    .srcColorBlendFactor(VK_BLEND_FACTOR_SRC_ALPHA).dstColorBlendFactor(VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA)
                    .colorBlendOp(VK_BLEND_OP_ADD)
                    .srcAlphaBlendFactor(VK_BLEND_FACTOR_SRC_ALPHA).dstAlphaBlendFactor(VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA)
                    .alphaBlendOp(VK_BLEND_OP_ADD);
            VkGraphicsPipelineCreateInfo.Buffer ci = VkGraphicsPipelineCreateInfo.calloc(1, stack);
            ci.get(0).sType$Default().pStages(stages)
                    .pVertexInputState(VkPipelineVertexInputStateCreateInfo.calloc(stack).sType$Default()
                            .pVertexBindingDescriptions(bind).pVertexAttributeDescriptions(attrs))
                    .pInputAssemblyState(VkPipelineInputAssemblyStateCreateInfo.calloc(stack).sType$Default()
                            .topology(lines ? VK_PRIMITIVE_TOPOLOGY_LINE_LIST : VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST))
                    .pViewportState(VkPipelineViewportStateCreateInfo.calloc(stack).sType$Default()
                            .viewportCount(1).scissorCount(1))
                    // Double-sided, like the GL path: shaped blocks mix windings.
                    .pRasterizationState(VkPipelineRasterizationStateCreateInfo.calloc(stack).sType$Default()
                            .polygonMode(VK_POLYGON_MODE_FILL).cullMode(VK_CULL_MODE_NONE)
                            .frontFace(VK_FRONT_FACE_COUNTER_CLOCKWISE).lineWidth(1f))
                    .pMultisampleState(VkPipelineMultisampleStateCreateInfo.calloc(stack).sType$Default()
                            .rasterizationSamples(VK_SAMPLE_COUNT_1_BIT))
                    // GL semantics: disabling the depth test also disables depth writes.
                    .pDepthStencilState(VkPipelineDepthStencilStateCreateInfo.calloc(stack).sType$Default()
                            .depthTestEnable(depth).depthWriteEnable(depth).depthCompareOp(VK_COMPARE_OP_LESS))
                    .pColorBlendState(VkPipelineColorBlendStateCreateInfo.calloc(stack).sType$Default().pAttachments(ba))
                    .pDynamicState(VkPipelineDynamicStateCreateInfo.calloc(stack).sType$Default()
                            .pDynamicStates(stack.ints(VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR)))
                    .layout(mPipelineLayout).renderPass(mRenderPass).subpass(0);
            LongBuffer h = stack.mallocLong(1);
            check(vkCreateGraphicsPipelines(mDevice, VK_NULL_HANDLE, ci, null, h), "vkCreateGraphicsPipelines");
            mPipelines.put(key, h.get(0));
            return h.get(0);
        }
    }

    // ------------------------------------------------------------------
    // Resources
    // ------------------------------------------------------------------

    private Mesh upload(MeshData d) {
        Buf v = hostBuffer(MemoryUtil.memByteBuffer(d.vertices), VK_BUFFER_USAGE_VERTEX_BUFFER_BIT);
        Buf i = hostBuffer(MemoryUtil.memByteBuffer(d.indices), VK_BUFFER_USAGE_INDEX_BUFFER_BIT);
        return new Mesh(v, i, d.indexCount, d.lines);
    }

    private void free(Mesh m) {
        destroy(m.vertices());
        destroy(m.indices());
    }

    /** Frees once the GPU can no longer be using it (after every frame in flight). */
    private void defer(Runnable r) {
        mDeferred[mFrame].add(r);
    }

    /**
     * A host-visible buffer holding {@code data}. Fine for an editor viewport (and
     * the norm on unified-memory GPUs); meshes change rarely and are drawn as-is.
     */
    private Buf hostBuffer(ByteBuffer data, int usage) {
        Buf b = buffer(data.remaining(), usage, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
        try (MemoryStack stack = stackPush()) {
            PointerBuffer p = stack.mallocPointer(1);
            check(vkMapMemory(mDevice, b.memory(), 0, data.remaining(), 0, p), "vkMapMemory");
            MemoryUtil.memCopy(MemoryUtil.memAddress(data), p.get(0), data.remaining());
            vkUnmapMemory(mDevice, b.memory());
        }
        return b;
    }

    private Buf buffer(long size, int usage, int memFlags) {
        try (MemoryStack stack = stackPush()) {
            LongBuffer h = stack.mallocLong(1);
            check(vkCreateBuffer(mDevice, VkBufferCreateInfo.calloc(stack).sType$Default()
                    .size(Math.max(size, 4)).usage(usage).sharingMode(VK_SHARING_MODE_EXCLUSIVE), null, h), "vkCreateBuffer");
            long buffer = h.get(0);
            VkMemoryRequirements req = VkMemoryRequirements.malloc(stack);
            vkGetBufferMemoryRequirements(mDevice, buffer, req);
            long mem = allocate(req, memFlags, stack);
            check(vkBindBufferMemory(mDevice, buffer, mem, 0), "vkBindBufferMemory");
            return new Buf(buffer, mem);
        }
    }

    private long allocate(VkMemoryRequirements req, int flags, MemoryStack stack) {
        int type = -1;
        for (int i = 0; i < mMemProps.memoryTypeCount(); i++) {
            if ((req.memoryTypeBits() & (1 << i)) != 0
                    && (mMemProps.memoryTypes(i).propertyFlags() & flags) == flags) {
                type = i;
                break;
            }
        }
        if (type < 0) {
            throw new IllegalStateException("No Vulkan memory type with flags " + flags);
        }
        LongBuffer h = stack.mallocLong(1);
        check(vkAllocateMemory(mDevice, VkMemoryAllocateInfo.calloc(stack).sType$Default()
                .allocationSize(req.size()).memoryTypeIndex(type), null, h), "vkAllocateMemory");
        return h.get(0);
    }

    private void destroy(Buf b) {
        vkDestroyBuffer(mDevice, b.buffer(), null);
        vkFreeMemory(mDevice, b.memory(), null);
    }

    private Tex image(int w, int h, int mips, int format, int usage, int aspect) {
        try (MemoryStack stack = stackPush()) {
            VkImageCreateInfo ci = VkImageCreateInfo.calloc(stack).sType$Default()
                    .imageType(VK_IMAGE_TYPE_2D).format(format).mipLevels(mips).arrayLayers(1)
                    .samples(VK_SAMPLE_COUNT_1_BIT).tiling(VK_IMAGE_TILING_OPTIMAL).usage(usage)
                    .sharingMode(VK_SHARING_MODE_EXCLUSIVE).initialLayout(VK_IMAGE_LAYOUT_UNDEFINED);
            ci.extent().width(w).height(h).depth(1);
            LongBuffer p = stack.mallocLong(1);
            check(vkCreateImage(mDevice, ci, null, p), "vkCreateImage");
            long image = p.get(0);
            VkMemoryRequirements req = VkMemoryRequirements.malloc(stack);
            vkGetImageMemoryRequirements(mDevice, image, req);
            long mem = allocate(req, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT, stack);
            check(vkBindImageMemory(mDevice, image, mem, 0), "vkBindImageMemory");
            return new Tex(image, mem, imageView(image, format, aspect, mips), VK_NULL_HANDLE);
        }
    }

    private long imageView(long image, int format, int aspect, int mips) {
        try (MemoryStack stack = stackPush()) {
            VkImageViewCreateInfo ci = VkImageViewCreateInfo.calloc(stack).sType$Default()
                    .image(image).viewType(VK_IMAGE_VIEW_TYPE_2D).format(format);
            ci.subresourceRange().aspectMask(aspect).levelCount(mips).layerCount(1);
            LongBuffer p = stack.mallocLong(1);
            check(vkCreateImageView(mDevice, ci, null, p), "vkCreateImageView");
            return p.get(0);
        }
    }

    private void destroy(Tex t) {
        if (t.set() != VK_NULL_HANDLE) {
            vkFreeDescriptorSets(mDevice, mDescriptorPool, t.set());
        }
        vkDestroyImageView(mDevice, t.view(), null);
        vkDestroyImage(mDevice, t.image(), null);
        vkFreeMemory(mDevice, t.memory(), null);
    }

    private Tex texture(int id) {
        if (id == 0) {
            return mWhite;
        }
        int rev = JGLTextureCache.revision(id);
        Tex t = mTextures.get(id);
        if (t != null && mTextureRevisions.getOrDefault(id, 0) != rev) {
            // Re-registered with a new image: retire the old one once in-flight frames are done with it.
            Tex old = t;
            if (old != mWhite) {
                defer(() -> destroy(old));
            }
            t = null;
        }
        if (t == null) {
            JGLTextureCache.Pixels px = JGLTextureCache.pixels(id);
            t = px == null ? mWhite : texture(px.rgba(), px.width(), px.height());
            mTextures.put(id, t);
            mTextureRevisions.put(id, rev);
        }
        return t;
    }

    /** Uploads RGBA8 pixels with a blitted mip chain (as glGenerateMipmap) and a descriptor set. */
    private Tex texture(ByteBuffer rgba, int w, int h) {
        int mips = Math.min(MIP_LEVELS, 32 - Integer.numberOfLeadingZeros(Math.max(w, h)));
        Tex img = image(w, h, mips, VK_FORMAT_R8G8B8A8_UNORM,
                VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_SAMPLED_BIT,
                VK_IMAGE_ASPECT_COLOR_BIT);
        Buf staging = hostBuffer(rgba, VK_BUFFER_USAGE_TRANSFER_SRC_BIT);
        try (MemoryStack stack = stackPush()) {
            PointerBuffer p = stack.mallocPointer(1);
            check(vkAllocateCommandBuffers(mDevice, VkCommandBufferAllocateInfo.calloc(stack).sType$Default()
                    .commandPool(mCommandPool).level(VK_COMMAND_BUFFER_LEVEL_PRIMARY).commandBufferCount(1), p),
                    "vkAllocateCommandBuffers");
            VkCommandBuffer cb = new VkCommandBuffer(p.get(0), mDevice);
            check(vkBeginCommandBuffer(cb, VkCommandBufferBeginInfo.calloc(stack).sType$Default()
                    .flags(VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT)), "vkBeginCommandBuffer");
            barrier(cb, img.image(), 0, mips, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                    0, VK_ACCESS_TRANSFER_WRITE_BIT, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT);
            VkBufferImageCopy.Buffer copy = VkBufferImageCopy.calloc(1, stack);
            copy.get(0).imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);
            copy.get(0).imageExtent().width(w).height(h).depth(1);
            vkCmdCopyBufferToImage(cb, staging.buffer(), img.image(), VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, copy);
            int mw = w, mh = h;
            for (int level = 1; level < mips; level++) {
                barrier(cb, img.image(), level - 1, 1, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                        VK_ACCESS_TRANSFER_WRITE_BIT, VK_ACCESS_TRANSFER_READ_BIT,
                        VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT);
                VkImageBlit.Buffer blit = VkImageBlit.calloc(1, stack);
                blit.get(0).srcSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).mipLevel(level - 1).layerCount(1);
                blit.get(0).srcOffsets(1).set(mw, mh, 1);
                mw = Math.max(1, mw / 2);
                mh = Math.max(1, mh / 2);
                blit.get(0).dstSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).mipLevel(level).layerCount(1);
                blit.get(0).dstOffsets(1).set(mw, mh, 1);
                vkCmdBlitImage(cb, img.image(), VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, img.image(),
                        VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, blit, VK_FILTER_LINEAR);
                barrier(cb, img.image(), level - 1, 1, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                        VK_ACCESS_TRANSFER_READ_BIT, VK_ACCESS_SHADER_READ_BIT,
                        VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT);
            }
            barrier(cb, img.image(), mips - 1, 1, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                    VK_ACCESS_TRANSFER_WRITE_BIT, VK_ACCESS_SHADER_READ_BIT,
                    VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT);
            check(vkEndCommandBuffer(cb), "vkEndCommandBuffer");
            check(vkQueueSubmit(mQueue, VkSubmitInfo.calloc(stack).sType$Default().pCommandBuffers(stack.pointers(cb)),
                    VK_NULL_HANDLE), "vkQueueSubmit");
            check(vkQueueWaitIdle(mQueue), "vkQueueWaitIdle");
            vkFreeCommandBuffers(mDevice, mCommandPool, cb);
            destroy(staging);

            LongBuffer set = stack.mallocLong(1);
            check(vkAllocateDescriptorSets(mDevice, VkDescriptorSetAllocateInfo.calloc(stack).sType$Default()
                    .descriptorPool(mDescriptorPool).pSetLayouts(stack.longs(mSetLayout)), set), "vkAllocateDescriptorSets");
            VkDescriptorImageInfo.Buffer info = VkDescriptorImageInfo.calloc(1, stack);
            info.get(0).sampler(mSampler).imageView(img.view()).imageLayout(VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
            VkWriteDescriptorSet.Buffer write = VkWriteDescriptorSet.calloc(1, stack);
            write.get(0).sType$Default().dstSet(set.get(0)).dstBinding(0).descriptorCount(1)
                    .descriptorType(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).pImageInfo(info);
            vkUpdateDescriptorSets(mDevice, write, null);
            return new Tex(img.image(), img.memory(), img.view(), set.get(0));
        }
    }

    private static void barrier(VkCommandBuffer cb, long image, int baseMip, int mips, int from, int to,
            int srcAccess, int dstAccess, int srcStage, int dstStage) {
        try (MemoryStack stack = stackPush()) {
            VkImageMemoryBarrier.Buffer b = VkImageMemoryBarrier.calloc(1, stack);
            b.get(0).sType$Default().oldLayout(from).newLayout(to).srcAccessMask(srcAccess).dstAccessMask(dstAccess)
                    .srcQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED).dstQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED)
                    .image(image).subresourceRange().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT)
                    .baseMipLevel(baseMip).levelCount(mips).layerCount(1);
            vkCmdPipelineBarrier(cb, srcStage, dstStage, 0, null, null, b);
        }
    }

    // ------------------------------------------------------------------
    // Offscreen capture (Render Image)
    // ------------------------------------------------------------------

    /**
     * Sends the next frame to an offscreen {@code width}×{@code height} image
     * instead of the swapchain. Draw one frame, then call {@link #endCapture()}
     * (always, even if drawing failed) to read it back and free the target.
     */
    public void beginCapture(int width, int height) {
        if (mCapture != null) {
            throw new IllegalStateException("An image capture is already in progress");
        }
        try (MemoryStack stack = stackPush()) {
            VkPhysicalDeviceProperties props = VkPhysicalDeviceProperties.malloc(stack);
            vkGetPhysicalDeviceProperties(mPhysical, props);
            int max = props.limits().maxImageDimension2D();
            if (width <= 0 || height <= 0 || width > max || height > max) {
                throw new IllegalArgumentException("A " + width + " × " + height
                        + " image is larger than this GPU allows (" + max + " × " + max + ").");
            }
            if (mCaptureRenderPass == VK_NULL_HANDLE) {
                mCaptureRenderPass = createCaptureRenderPass(stack);
            }
            Tex color = image(width, height, 1, mColorFormat,
                    VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT, VK_IMAGE_ASPECT_COLOR_BIT);
            Tex depth = image(width, height, 1, mDepthFormat,
                    VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT, VK_IMAGE_ASPECT_DEPTH_BIT);
            LongBuffer p = stack.mallocLong(1);
            check(vkCreateFramebuffer(mDevice, VkFramebufferCreateInfo.calloc(stack).sType$Default()
                    .renderPass(mCaptureRenderPass).pAttachments(stack.longs(color.view(), depth.view()))
                    .width(width).height(height).layers(1), null, p), "vkCreateFramebuffer");
            Buf readback = buffer((long) width * height * 4, VK_BUFFER_USAGE_TRANSFER_DST_BIT,
                    VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
            mCapture = new Capture(width, height, color, depth, p.get(0), readback);
            mCaptureDrawn = false;
        }
    }

    /**
     * Ends a capture started by {@link #beginCapture}: returns the drawn frame
     * (opaque RGB, top row first), or null if none was drawn, and frees the target.
     */
    public BufferedImage endCapture() {
        Capture c = mCapture;
        if (c == null) {
            return null;
        }
        mCapture = null;
        // A frame that failed mid-recording leaves its command buffer open (the
        // next beginFrame resets it); its fence was never reset, so nothing waits on it.
        mCmd = null;
        vkDeviceWaitIdle(mDevice);
        try {
            if (!mCaptureDrawn) {
                return null;
            }
            try (MemoryStack stack = stackPush()) {
                PointerBuffer ptr = stack.mallocPointer(1);
                check(vkMapMemory(mDevice, c.readback().memory(), 0, VK_WHOLE_SIZE, 0, ptr), "vkMapMemory");
                ByteBuffer px = MemoryUtil.memByteBuffer(ptr.get(0), c.w() * c.h() * 4);
                boolean bgra = mColorFormat == VK_FORMAT_B8G8R8A8_UNORM || mColorFormat == VK_FORMAT_B8G8R8A8_SRGB;
                int[] rgb = new int[c.w() * c.h()];
                for (int i = 0; i < rgb.length; i++) {
                    int a = px.get(i * 4) & 0xFF;
                    int g = px.get(i * 4 + 1) & 0xFF;
                    int b = px.get(i * 4 + 2) & 0xFF;
                    rgb[i] = bgra ? (b << 16) | (g << 8) | a : (a << 16) | (g << 8) | b;
                }
                vkUnmapMemory(mDevice, c.readback().memory());
                BufferedImage img = new BufferedImage(c.w(), c.h(), BufferedImage.TYPE_INT_RGB);
                img.setRGB(0, 0, c.w(), c.h(), rgb, 0, c.w());
                return img;
            }
        } finally {
            vkDestroyFramebuffer(mDevice, c.framebuffer(), null);
            destroy(c.color());
            destroy(c.depth());
            destroy(c.readback());
        }
    }

    private boolean beginCaptureFrame(Color4f clear) {
        Capture c = mCapture;
        try (MemoryStack stack = stackPush()) {
            check(vkWaitForFences(mDevice, mFences[mFrame], true, Long.MAX_VALUE), "vkWaitForFences");
            for (Runnable r : mDeferred[mFrame]) {
                r.run();
            }
            mDeferred[mFrame].clear();
            // The fence is reset just before submitting (endCaptureFrame), so a frame
            // that fails while recording can't leave it unsignalled.
            mCmd = mCommands[mFrame];
            check(vkResetCommandBuffer(mCmd, 0), "vkResetCommandBuffer");
            check(vkBeginCommandBuffer(mCmd, VkCommandBufferBeginInfo.calloc(stack).sType$Default()
                    .flags(VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT)), "vkBeginCommandBuffer");
            recordShadowPass();
            VkClearValue.Buffer clears = VkClearValue.calloc(2, stack);
            clears.get(0).color().float32(0, clear.x).float32(1, clear.y).float32(2, clear.z).float32(3, clear.w);
            clears.get(1).depthStencil().depth(1f);
            VkRenderPassBeginInfo rp = VkRenderPassBeginInfo.calloc(stack).sType$Default()
                    .renderPass(mCaptureRenderPass).framebuffer(c.framebuffer()).pClearValues(clears);
            rp.renderArea().extent().width(c.w()).height(c.h());
            vkCmdBeginRenderPass(mCmd, rp, VK_SUBPASS_CONTENTS_INLINE);
            VkViewport.Buffer vp = VkViewport.calloc(1, stack);
            vp.get(0).width(c.w()).height(c.h()).minDepth(0f).maxDepth(1f);
            vkCmdSetViewport(mCmd, 0, vp);
            VkRect2D.Buffer scissor = VkRect2D.calloc(1, stack);
            scissor.get(0).extent().width(c.w()).height(c.h());
            vkCmdSetScissor(mCmd, 0, scissor);
            mBoundPipeline = VK_NULL_HANDLE;
            return true;
        }
    }

    private void endCaptureFrame() {
        Capture c = mCapture;
        vkCmdEndRenderPass(mCmd); // leaves the colour image in TRANSFER_SRC_OPTIMAL
        try (MemoryStack stack = stackPush()) {
            VkBufferImageCopy.Buffer copy = VkBufferImageCopy.calloc(1, stack);
            copy.get(0).imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);
            copy.get(0).imageExtent().width(c.w()).height(c.h()).depth(1);
            vkCmdCopyImageToBuffer(mCmd, c.color().image(), VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                    c.readback().buffer(), copy);
            VkBufferMemoryBarrier.Buffer toHost = VkBufferMemoryBarrier.calloc(1, stack);
            toHost.get(0).sType$Default().srcAccessMask(VK_ACCESS_TRANSFER_WRITE_BIT).dstAccessMask(VK_ACCESS_HOST_READ_BIT)
                    .srcQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED).dstQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED)
                    .buffer(c.readback().buffer()).offset(0).size(VK_WHOLE_SIZE);
            vkCmdPipelineBarrier(mCmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_HOST_BIT, 0, null, toHost, null);
            check(vkEndCommandBuffer(mCmd), "vkEndCommandBuffer");
            check(vkResetFences(mDevice, mFences[mFrame]), "vkResetFences");
            check(vkQueueSubmit(mQueue, VkSubmitInfo.calloc(stack).sType$Default().pCommandBuffers(stack.pointers(mCmd)),
                    mFences[mFrame]), "vkQueueSubmit");
            check(vkWaitForFences(mDevice, mFences[mFrame], true, Long.MAX_VALUE), "vkWaitForFences");
        }
        mCaptureDrawn = true;
        mMeshes.endFrame();
        mCmd = null;
        mFrame = (mFrame + 1) % FRAMES_IN_FLIGHT;
    }

    /**
     * Same attachments as {@link #mRenderPass} (so the pipelines stay compatible),
     * but the colour ends in TRANSFER_SRC_OPTIMAL, ready to copy into a buffer.
     */
    private long createCaptureRenderPass(MemoryStack stack) {
        VkAttachmentDescription.Buffer att = VkAttachmentDescription.calloc(2, stack);
        att.get(0).format(mColorFormat).samples(VK_SAMPLE_COUNT_1_BIT)
                .loadOp(VK_ATTACHMENT_LOAD_OP_CLEAR).storeOp(VK_ATTACHMENT_STORE_OP_STORE)
                .stencilLoadOp(VK_ATTACHMENT_LOAD_OP_DONT_CARE).stencilStoreOp(VK_ATTACHMENT_STORE_OP_DONT_CARE)
                .initialLayout(VK_IMAGE_LAYOUT_UNDEFINED).finalLayout(VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
        att.get(1).format(mDepthFormat).samples(VK_SAMPLE_COUNT_1_BIT)
                .loadOp(VK_ATTACHMENT_LOAD_OP_CLEAR).storeOp(VK_ATTACHMENT_STORE_OP_DONT_CARE)
                .stencilLoadOp(VK_ATTACHMENT_LOAD_OP_DONT_CARE).stencilStoreOp(VK_ATTACHMENT_STORE_OP_DONT_CARE)
                .initialLayout(VK_IMAGE_LAYOUT_UNDEFINED).finalLayout(VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL);
        VkAttachmentReference.Buffer colorRef = VkAttachmentReference.calloc(1, stack);
        colorRef.get(0).attachment(0).layout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
        VkAttachmentReference depthRef = VkAttachmentReference.calloc(stack)
                .attachment(1).layout(VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL);
        VkSubpassDescription.Buffer subpass = VkSubpassDescription.calloc(1, stack);
        subpass.get(0).pipelineBindPoint(VK_PIPELINE_BIND_POINT_GRAPHICS).colorAttachmentCount(1)
                .pColorAttachments(colorRef).pDepthStencilAttachment(depthRef);
        int stages = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT | VK_PIPELINE_STAGE_EARLY_FRAGMENT_TESTS_BIT;
        VkSubpassDependency.Buffer dep = VkSubpassDependency.calloc(2, stack);
        dep.get(0).srcSubpass(VK_SUBPASS_EXTERNAL).dstSubpass(0).srcStageMask(stages).dstStageMask(stages)
                .dstAccessMask(VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT | VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT);
        dep.get(1).srcSubpass(0).dstSubpass(VK_SUBPASS_EXTERNAL)
                .srcStageMask(VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT).dstStageMask(VK_PIPELINE_STAGE_TRANSFER_BIT)
                .srcAccessMask(VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT).dstAccessMask(VK_ACCESS_TRANSFER_READ_BIT);
        LongBuffer h = stack.mallocLong(1);
        check(vkCreateRenderPass(mDevice, VkRenderPassCreateInfo.calloc(stack).sType$Default()
                .pAttachments(att).pSubpasses(subpass).pDependencies(dep), null, h), "vkCreateRenderPass");
        return h.get(0);
    }

    // ------------------------------------------------------------------
    // Teardown / errors
    // ------------------------------------------------------------------

    @Override
    public void dispose() {
        if (mDevice != null) {
            vkDeviceWaitIdle(mDevice); // best effort; a lost device returns an error here
            for (List<Runnable> l : mDeferred) {
                l.forEach(Runnable::run);
                l.clear();
            }
            mMeshes.clear();
            for (List<Runnable> l : mDeferred) {
                l.forEach(Runnable::run);
                l.clear();
            }
            for (Tex t : new HashSet<>(mTextures.values())) {
                if (t != mWhite) {
                    destroy(t);
                }
            }
            mTextures.clear();
            mTextureRevisions.clear();
            if (mWhite != null) {
                destroy(mWhite);
            }
            if (mShadowImage != null) {
                vkDestroyFramebuffer(mDevice, mShadowFramebuffer, null);
                destroy(mShadowImage);
            }
            if (mShadowPipeline != VK_NULL_HANDLE) {
                vkDestroyPipeline(mDevice, mShadowPipeline, null);
            }
            if (mShadowRenderPass != VK_NULL_HANDLE) {
                vkDestroyRenderPass(mDevice, mShadowRenderPass, null);
            }
            if (mShadowSampler != VK_NULL_HANDLE) {
                vkDestroySampler(mDevice, mShadowSampler, null);
            }
            if (mShadowVertModule != VK_NULL_HANDLE) {
                vkDestroyShaderModule(mDevice, mShadowVertModule, null);
            }
            destroySwapchainResources();
            if (mSwapchain != VK_NULL_HANDLE) {
                vkDestroySwapchainKHR(mDevice, mSwapchain, null);
            }
            mPipelines.values().forEach(p -> vkDestroyPipeline(mDevice, p, null));
            for (int i = 0; i < FRAMES_IN_FLIGHT; i++) {
                vkDestroyFence(mDevice, mFences[i], null);
                vkDestroySemaphore(mDevice, mAcquired[i], null);
            }
            vkDestroyCommandPool(mDevice, mCommandPool, null);
            vkDestroyDescriptorPool(mDevice, mDescriptorPool, null);
            vkDestroySampler(mDevice, mSampler, null);
            vkDestroyShaderModule(mDevice, mVertModule, null);
            vkDestroyShaderModule(mDevice, mFragModule, null);
            vkDestroyPipelineLayout(mDevice, mPipelineLayout, null);
            vkDestroyDescriptorSetLayout(mDevice, mSetLayout, null);
            if (mShadowSetLayout != VK_NULL_HANDLE) {
                vkDestroyDescriptorSetLayout(mDevice, mShadowSetLayout, null);
            }
            vkDestroyRenderPass(mDevice, mRenderPass, null);
            if (mCaptureRenderPass != VK_NULL_HANDLE) {
                vkDestroyRenderPass(mDevice, mCaptureRenderPass, null);
            }
            vkDestroyDevice(mDevice, null);
            mDevice = null;
        }
        if (mInstance != null) {
            if (mSurface != VK_NULL_HANDLE) {
                vkDestroySurfaceKHR(mInstance, mSurface, null);
                mSurface = VK_NULL_HANDLE;
            }
            vkDestroyInstance(mInstance, null);
            mInstance = null;
        }
        if (mMetalLayer != NULL) {
            // Take it off the window (asynchronously: the main thread may be waiting on the EDT).
            JNI.callPPPPV(mSurfaceLayers, sel_getUid("performSelectorOnMainThread:withObject:waitUntilDone:"),
                    sel_getUid("setLayer:"), NULL, (byte) 0, OBJC_MSG_SEND);
            msgSend(mMetalLayer, "release");
            mMetalLayer = NULL;
        }
        mMemProps.free();
    }

    private static void check(int result, String what) {
        if (result == VK_ERROR_DEVICE_LOST) {
            throw new DeviceLostException(what + ": VK_ERROR_DEVICE_LOST");
        }
        if (result < 0) {
            throw new IllegalStateException(what + " failed: VkResult " + result);
        }
    }
}
