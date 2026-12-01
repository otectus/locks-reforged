package melonslise.locks.client.event;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.google.common.collect.Lists;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import melonslise.locks.Locks;
import melonslise.locks.client.init.LocksRenderTypes;
import melonslise.locks.client.util.LocksClientUtil;
import melonslise.locks.common.config.LocksServerConfig;
import melonslise.locks.common.init.LocksAttachments;
import melonslise.locks.common.init.LocksTagHelper;
import melonslise.locks.common.storage.LockableHandler;
import melonslise.locks.common.storage.LocksLevelServices;
import melonslise.locks.common.storage.Selection;
import melonslise.locks.common.util.Lockable;
import melonslise.locks.common.util.SwingProgress;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import melonslise.locks.common.enchantment.EnchantmentPolicy;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

@EventBusSubscriber(modid = Locks.ID, value = Dist.CLIENT)
public final class LocksClientGameEvents
{
	public static Lockable tooltipLockable;

	// Cached quaternions to avoid per-frame allocation during lock rendering
	private static final Quaternionf LOCK_ROT_Y = new Quaternionf();
	private static final Quaternionf LOCK_ROT_X = new Quaternionf();
	private static final Quaternionf LOCK_ROT_Z = new Quaternionf();

	private LocksClientGameEvents() {}

	/**
	 * Sneak + right-click on air with an empty main hand opens the key ring worn in a Curios slot. NeoForge reports that
	 * gesture only on the client (RightClickEmpty), so the client asks the server, which re-checks every condition and
	 * picks the ring itself. Never fires for clicks on blocks or entities, so lock removal, chest opening and itemless
	 * picking keep their own gestures.
	 */
	@SubscribeEvent
	public static void onRightClickEmpty(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickEmpty e)
	{
		Player player = e.getEntity();
		if(e.getHand() != InteractionHand.MAIN_HAND || !player.isShiftKeyDown() || !player.getMainHandItem().isEmpty())
			return;
		if(!melonslise.locks.common.compat.CuriosHelper.isLoaded() || melonslise.locks.common.compat.CuriosHelper.equippedRings(player).isEmpty())
			return;
		net.neoforged.neoforge.network.PacketDistributor.sendToServer(melonslise.locks.common.network.toserver.OpenEquippedRingPayload.INSTANCE);
	}

	@SubscribeEvent
	public static void onClientTick(ClientTickEvent.Post e)
	{
		Minecraft mc = Minecraft.getInstance();
		if(mc.level == null || mc.isPaused())
			return;
		LocksLevelServices.get(mc.level).getLoaded().values().forEach(lkb -> lkb.tick());
	}

	// The client's lockable handler hangs off the ClientLevel, so it has to go when the connection does. The
	// server side already clears its own from LevelEvent.Unload and ServerStoppedEvent.
	@SubscribeEvent
	public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut e)
	{
		if(e.getPlayer() != null)
			LocksLevelServices.clear(e.getPlayer().level());
		tooltipLockable = null;
		cachedEnchantStack = null;
		cachedEnchantNames = null;
	}

	@SubscribeEvent
	public static void onRenderWorld(RenderLevelStageEvent e)
	{
		if(e.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS)
			return;
		Minecraft mc = Minecraft.getInstance();
		PoseStack mtx = e.getPoseStack();
		MultiBufferSource.BufferSource buf = mc.renderBuffers().bufferSource();

		// 1.20.1 drove renderLocks from LevelRendererMixin rather than from here, because the mixin's injection
		// point survived water and Fabulous graphics. That mixin has no 1.21.1 injection point left, so the locks
		// are drawn from the event now, and the event hands over the real frustum. AFTER_TRANSLUCENT_BLOCKS is
		// the closest equivalent of the old call site; if locks turn out to disappear underwater or under
		// Fabulous, AFTER_PARTICLES and AFTER_LEVEL are the fallbacks. Manual QA item.
		renderLocks(mtx, buf, e.getFrustum(), e.getPartialTick().getGameTimeDeltaPartialTick(true));
		renderSelection(mtx, buf);
	}

	public static boolean holdingPick(Player player)
	{
		for(InteractionHand hand : InteractionHand.values())
			if(LocksTagHelper.isLockPick(player.getItemInHand(hand)))
				return true;
		return false;
	}

	// Registered by LocksClientModEvents directly above VanillaGuiLayers.HOTBAR, which is where the 1.20.1
	// RenderGuiOverlayEvent.Pre(HOTBAR) handler drew. The old overlay check is now the layer ordering.
	public static void renderLockTooltipLayer(GuiGraphics gui, DeltaTracker delta)
	{
		Minecraft mc = Minecraft.getInstance();
		if(tooltipLockable == null || mc.level == null || mc.player == null)
			return;
		if(holdingPick(mc.player) && !LocksServerConfig.HIDE_HUD_TOOLTIP.get())
		{
			PoseStack mtx = gui.pose();
			Lockable.State state = tooltipLockable.getLockState(mc.level);
			if(state == null)
			{
				tooltipLockable = null;
				return;
			}
			Vector3f vec = LocksClientUtil.worldToScreen(state.pos, delta.getGameTimeDeltaPartialTick(true));
			if (vec.z < 0f)
			{
				mtx.pushPose();
				mtx.translate(vec.x, vec.y, 0f);
				List<Component> tooltipLines = tooltipLockable.stack.getTooltipLines(Item.TooltipContext.of(mc.level), mc.player, mc.options.advancedItemTooltips ? TooltipFlag.Default.ADVANCED : TooltipFlag.Default.NORMAL);
				filterEnchantmentLines(tooltipLockable.stack, tooltipLines);
				gui.flush();
				renderHudTooltip(mtx, Lists.transform(tooltipLines, Component::getVisualOrderText), mc.font);
				mtx.popPose();
			}
		}
		tooltipLockable = null;
	}

	private static ItemStack cachedEnchantStack;
	private static Set<String> cachedEnchantNames;

	public static final String DISABLED_ENCHANTMENTS_KEY = Locks.ID + ".tooltip.disabled_enchantments";

	/**
	 * Explains, without touching the stack, which of its Locks Reforged enchantments this server has disabled: the
	 * enchantment stays in the item's data and works again if re-enabled, it just does nothing here. Books included
	 * (their stored enchantments). Reads the policy the server synced to this client, so it is presentation only —
	 * never used for any server decision.
	 */
	@SubscribeEvent
	public static void onItemTooltip(ItemTooltipEvent e)
	{
		ItemStack stack = e.getItemStack();
		if(stack.isEmpty())
			return;
		ItemEnchantments enchantments = EnchantmentHelper.getEnchantmentsForCrafting(stack);
		if(enchantments.isEmpty())
			return;
		MutableComponent names = null;
		for(Holder<Enchantment> enchantment : enchantments.keySet())
		{
			if(!EnchantmentPolicy.isLocksEnchantment(enchantment) || EnchantmentPolicy.isEnabled(enchantment))
				continue;
			Component name = enchantment.value().description();
			names = names == null ? Component.empty().append(name) : names.append(", ").append(name);
		}
		if(names != null)
			e.getToolTip().add(Component.translatable(DISABLED_ENCHANTMENTS_KEY, names).withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
	}

	private static List<Component> filterEnchantmentLines(ItemStack stack, List<Component> lines)
	{
		if(!LocksServerConfig.HIDE_HUD_ENCHANTMENTS.get())
			return lines;
		// The disabled-enchantment note names enchantments too, so it is hidden along with them.
		lines.removeIf(line -> line.getContents() instanceof TranslatableContents tc && DISABLED_ENCHANTMENTS_KEY.equals(tc.getKey()));
		Set<String> enchantNames;
		if(stack == cachedEnchantStack && cachedEnchantNames != null)
		{
			enchantNames = cachedEnchantNames;
		}
		else
		{
			// Enchantments live in a data component now and are keyed by Holder, so the display name comes off
			// the static Enchantment.getFullname instead of an instance method.
			ItemEnchantments enchantments = stack.getEnchantments();
			enchantNames = new HashSet<>();
			for(Object2IntMap.Entry<Holder<Enchantment>> entry : enchantments.entrySet())
				enchantNames.add(Enchantment.getFullname(entry.getKey(), entry.getIntValue()).getString());
			cachedEnchantStack = stack;
			cachedEnchantNames = enchantNames;
		}
		if(enchantNames.isEmpty())
			return lines;
		lines.removeIf(line -> enchantNames.contains(line.getString()));
		return lines;
	}

	public static void renderLocks(PoseStack mtx, MultiBufferSource.BufferSource buf, Frustum ch, float pt)
	{
		Minecraft mc = Minecraft.getInstance();
		Vec3 o = LocksClientUtil.getCamera().getPosition();
		BlockPos.MutableBlockPos mut = new BlockPos.MutableBlockPos();

		double dMin = 0d;
		Vec3 look = o.add(mc.player.getViewVector(pt));

		LockableHandler handler = LocksLevelServices.get(mc.level);
		for(Lockable lkb : handler.getLoaded().values())
		{
			Lockable.State state = lkb.getLockState(mc.level);
			if(state == null || !LocksClientUtil.inRange(state, o) || !LocksClientUtil.inView(state, ch))
				continue;

			double d = o.subtract(state.pos).lengthSqr();
			if(d <= 25d)
			{
				double d1 = LocksClientUtil.distanceToLineSq(state.pos, o, look);
				if(d1 <= 4d && (dMin == 0d || d1 < dMin))
				{
					tooltipLockable = lkb;
					dMin = d1;
				}
			}

			mtx.pushPose();
			// For some reason translating by negative player position and then the point coords causes jittering in very big z and x coords. Why? Thus we use 1 translation instead
			mtx.translate(state.pos.x - o.x, state.pos.y - o.y, state.pos.z - o.z);
			mtx.mulPose(LOCK_ROT_Y.rotationY((float) Math.toRadians(-state.tr.dir.toYRot() - 180f)));
			if(state.tr.face != AttachFace.WALL)
				mtx.mulPose(LOCK_ROT_X.rotationX((float) Math.toRadians(90f)));
			mtx.translate(0d, 0.1d, 0d);
			mtx.mulPose(LOCK_ROT_Z.rotationZ((float) Math.toRadians(Mth.sin(LocksClientUtil.cubicBezier1d(1f, 1f, SwingProgress.normalized(lkb.oldSwingTicks, lkb.swingTicks, lkb.maxSwingTicks, pt)) * lkb.maxSwingTicks / 5f * 3.14f) * 10f)));
			mtx.translate(0d, -0.1d, 0d);
			mtx.scale(0.5f, 0.5f, 0.5f);
			int light = LevelRenderer.getLightColor(mc.level, mut.set(state.pos.x, state.pos.y, state.pos.z));
			mc.getItemRenderer().renderStatic(lkb.stack, ItemDisplayContext.FIXED, light, OverlayTexture.NO_OVERLAY, mtx, buf, mc.level, 0);
			mtx.popPose();
		}
		buf.endBatch();
	}

	public static void renderSelection(PoseStack mtx, MultiBufferSource.BufferSource buf)
	{
		Minecraft mc = Minecraft.getInstance();
		Vec3 o = LocksClientUtil.getCamera().getPosition();
		Selection select = mc.player.getData(LocksAttachments.SELECTION);
		BlockPos pos = select.get();
		if(pos == null)
			return;
		BlockPos pos1 = mc.hitResult instanceof BlockHitResult ? ((BlockHitResult) mc.hitResult).getBlockPos() : pos;
		boolean allow = (Math.abs((long) pos.getX() - pos1.getX()) + 1) * (Math.abs((long) pos.getY() - pos1.getY()) + 1) * (Math.abs((long) pos.getZ() - pos1.getZ()) + 1) <= LocksServerConfig.MAX_LOCKABLE_VOLUME.get() && LocksServerConfig.canLock(mc.level, pos1);
		// Same as above
		LevelRenderer.renderLineBox(mtx, buf.getBuffer(LocksRenderTypes.OVERLAY_LINES), Math.min(pos.getX(), pos1.getX()) - o.x, Math.min(pos.getY(), pos1.getY()) - o.y, Math.min(pos.getZ(), pos1.getZ()) - o.z, Math.max(pos.getX(), pos1.getX()) + 1d - o.x, Math.max(pos.getY(), pos1.getY()) + 1d - o.y, Math.max(pos.getZ(), pos1.getZ()) + 1d - o.z, allow ? 0f : 1f, allow ? 1f : 0f, 0f, 0.5f);
		buf.endBatch(LocksRenderTypes.OVERLAY_LINES);
	}

	// Taken from Screen and modified to draw and fancy line and square and removed color recalculation
	public static void renderHudTooltip(PoseStack mtx, List<? extends FormattedCharSequence> lines, Font font)
	{
		if (lines.isEmpty())
			return;
		int width = 0;
		for (FormattedCharSequence line : lines)
		{
			int j = font.width(line);
			if (j > width)
				width = j;
		}

		int x = 36;
		int y = -36;
		int height = 8;
		if (lines.size() > 1)
			height += 2 + (lines.size() - 1) * 10;

		mtx.pushPose();

		BufferBuilder buf = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
		LocksClientUtil.square(buf, mtx, 0f, 0f, 4f, 0.05f, 0f, 0.3f, 0.8f);
		LocksClientUtil.line(buf, mtx, 1f, -1f, x / 3f + 0.6f, y / 2f, 2f, 0.05f, 0f, 0.3f, 0.8f);
		LocksClientUtil.line(buf, mtx, x / 3f, y / 2f, x - 3f, y / 2f, 2f, 0.05f, 0f, 0.3f, 0.8f);
		// line(buf, last, 1f, -1f, x - 3f, y / 2f, 2f, 0.05f, 0f, 0.3f, 0.8f);
		LocksClientUtil.vGradient(buf, mtx, x - 3, y - 4, x + width + 3, y - 3, 0.0627451f, 0f, 0.0627451f, 0.9411765f, 0.0627451f, 0f, 0.0627451f, 0.9411765f);
		LocksClientUtil.vGradient(buf, mtx, x - 3, y + height + 3, x + width + 3, y + height + 4, 0.0627451f, 0f, 0.0627451f, 0.9411765f, 0.0627451f, 0f, 0.0627451f, 0.9411765f);
		LocksClientUtil.vGradient(buf, mtx, x - 3, y - 3, x + width + 3, y + height + 3, 0.0627451f, 0f, 0.0627451f, 0.9411765f, 0.0627451f, 0f, 0.0627451f, 0.9411765f);
		LocksClientUtil.vGradient(buf, mtx, x - 4, y - 3, x - 3, y + height + 3, 0.0627451f, 0f, 0.0627451f, 0.9411765f, 0.0627451f, 0f, 0.0627451f, 0.9411765f);
		LocksClientUtil.vGradient(buf, mtx, x + width + 3, y - 3, x + width + 4, y + height + 3, 0.0627451f, 0f, 0.0627451f, 0.9411765f, 0.0627451f, 0f, 0.0627451f, 0.9411765f);
		LocksClientUtil.vGradient(buf, mtx, x - 3, y - 3 + 1, x - 3 + 1, y + height + 3 - 1, 0.3137255f, 0f, 1f, 0.3137255f, 0.15686275f, 0f, 0.49803922f, 0.3137255f);
		LocksClientUtil.vGradient(buf, mtx, x + width + 2, y - 3 + 1, x + width + 3, y + height + 3 - 1, 0.3137255f, 0f, 1f, 0.3137255f, 0.15686275f, 0f, 0.49803922f, 0.3137255f);
		LocksClientUtil.vGradient(buf, mtx, x - 3, y - 3, x + width + 3, y - 3 + 1, 0.3137255f, 0f, 1f, 0.3137255f, 0.3137255f, 0f, 1f, 0.3137255f);
		LocksClientUtil.vGradient(buf, mtx, x - 3, y + height + 2, x + width + 3, y + height + 3, 0.15686275f, 0f, 0.49803922f, 0.3137255f, 0.15686275f, 0f, 0.49803922f, 0.3137255f);
		RenderSystem.enableDepthTest();
		RenderSystem.enableBlend();
		RenderSystem.defaultBlendFunc();
		RenderSystem.setShader(net.minecraft.client.renderer.GameRenderer::getPositionColorShader);
		BufferUploader.drawWithShader(buf.buildOrThrow());
		RenderSystem.disableBlend();
		// MultiBufferSource.immediate wants a ByteBufferBuilder now, not the Tesselator's BufferBuilder. The
		// shared render buffer source is the very object GuiGraphics batches into, so reuse it rather than
		// allocating one per frame.
		MultiBufferSource.BufferSource buf1 = Minecraft.getInstance().renderBuffers().bufferSource();

		Matrix4f last = mtx.last().pose();
		for (int a = 0; a < lines.size(); ++a)
		{
			FormattedCharSequence line = lines.get(a);
			if (line != null)
				font.drawInBatch(line, (float) x, (float) y, -1, true, last, buf1, Font.DisplayMode.NORMAL, 0, 15728880);
			if (a == 0)
				y += 2;
			y += 10;
		}

		buf1.endBatch();

		mtx.popPose();
	}
}
