package melonslise.locks.client.gui;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiConsumer;

import com.mojang.blaze3d.vertex.PoseStack;

import melonslise.locks.Locks;
import melonslise.locks.client.gui.sprite.SpringSprite;
import melonslise.locks.client.gui.sprite.Sprite;
import melonslise.locks.client.gui.sprite.TextureInfo;
import melonslise.locks.client.gui.sprite.action.AccelerateAction;
import melonslise.locks.client.gui.sprite.action.FadeAction;
import melonslise.locks.client.gui.sprite.action.IAction;
import melonslise.locks.client.gui.sprite.action.MoveAction;
import melonslise.locks.client.gui.sprite.action.WaitAction;
import melonslise.locks.common.container.LockPickingContainer;
import melonslise.locks.common.container.LockPickingMode;
import melonslise.locks.common.network.toserver.TryPinPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.network.PacketDistributor;

@OnlyIn(Dist.CLIENT)
public class LockPickingScreen extends AbstractContainerScreen<LockPickingContainer>
{
	public static final Component HINT = Component.translatable(Locks.ID + ".gui.lockpicking.open");

	public static final TextureInfo
		FRONT_WALL_TEX = new TextureInfo(6, 0, 4, 60, 48, 80),
		COLUMN_TEX = new TextureInfo(10, 0, 8, 60, 48, 80),
		INNER_WALL_TEX = new TextureInfo(18, 0, 4, 60, 48, 80),
		BACK_WALL_TEX = new TextureInfo(22, 0, 4, 60, 48, 80),
		HANDLE_TEX = new TextureInfo(26, 0, 19, 73, 48, 80),
		UPPER_PIN_TEX = new TextureInfo(0, 0, 6, 8, 48, 80),
		LOCK_PICK_TEX = new TextureInfo(0, 0, 160, 12, 160, 16);
	public static final TextureInfo[] PIN_TUMBLER_TEX = new TextureInfo[] {
		new TextureInfo(0, 8, 6, 11, 48, 80),
		new TextureInfo(0, 19, 6, 13, 48, 80),
		new TextureInfo(0, 32, 6, 15, 48, 80) };
	public static final TextureInfo[] SPRING_TEX = new TextureInfo[] {
		new TextureInfo(0, 57, 6, 23, 48, 80),
		new TextureInfo(6, 60, 6, 20, 48, 80),
		new TextureInfo(12, 64, 6, 16, 48, 80),
		new TextureInfo(18, 69, 6, 11, 48, 80),
		new TextureInfo(24, 73, 6, 7, 48, 80) };

	public final ResourceLocation lockTex;
	protected ResourceLocation pickTex;

	protected Collection<Sprite> sprites;
	protected Sprite lockPick, leftPickPart, rightPickPart;
	protected Sprite[] pinTumblers, upperPins, springs;

	public final BiConsumer<IAction<Sprite>, Sprite> unfreezeCb = (action, sprite) -> this.frozen = false;
	public final BiConsumer<IAction<Sprite>, Sprite> resetPickCb = (action, sprite) -> this.resetPick();

	public final int length;
	public final boolean pins[];
	public final InteractionHand hand;
	public final LockPickingMode mode;

	protected int currPin;

	// One outstanding request at a time. The sequence identifies it, so a late or duplicated result from an
	// earlier attempt is discarded instead of animating the wrong pin; the timeout keeps a dropped result from
	// freezing the minigame forever.
	protected static final int RESPONSE_TIMEOUT_TICKS = 60;
	protected int nextSequence = 1;
	protected int pendingSequence = 0;
	protected int pendingTicks;

	protected boolean frozen = true;

	public LockPickingScreen(LockPickingContainer cont, Inventory inv, Component title)
	{
		super(cont, inv, title);
		this.length = cont.lockable.lock.getLength();
		this.pins = new boolean[this.length];
		this.hand = cont.hand;
		this.mode = cont.mode;
		this.lockTex = getTextureFor(cont.lockable.stack);
		this.imageWidth = (FRONT_WALL_TEX.width + this.length * (COLUMN_TEX.width + INNER_WALL_TEX.width)) * 2;
		this.imageHeight = HANDLE_TEX.height * 2;
		this.sprites = new ArrayDeque<>(this.length * 3 + 4);
		this.pinTumblers = new Sprite[this.length];
		this.upperPins = new Sprite[this.length];
		this.springs = new Sprite[this.length];
		for(int a = 0; a < this.pinTumblers.length; ++a)
		{
			int r = ThreadLocalRandom.current().nextInt(3);
			this.pinTumblers[a] = this.addSprite(new Sprite(PIN_TUMBLER_TEX[r]).position(FRONT_WALL_TEX.width + 1 + a * (COLUMN_TEX.width + INNER_WALL_TEX.width), 43 - PIN_TUMBLER_TEX[r].height));
			this.upperPins[a] = new Sprite(UPPER_PIN_TEX).position(FRONT_WALL_TEX.width + 1 + a * (COLUMN_TEX.width + INNER_WALL_TEX.width), 43 - PIN_TUMBLER_TEX[r].height - UPPER_PIN_TEX.height);
			this.springs[a] = this.addSprite(new SpringSprite(SPRING_TEX, this.upperPins[a]).position(FRONT_WALL_TEX.width + 1 + a * (COLUMN_TEX.width + INNER_WALL_TEX.width), 3));
			this.addSprite(this.upperPins[a]);
		}
		this.lockPick = this.addSprite(new Sprite(LOCK_PICK_TEX).position(0f, -4 + COLUMN_TEX.height - LOCK_PICK_TEX.height));
		this.resetPick();
		this.rightPickPart = this.addSprite(new Sprite(new TextureInfo(0, 0, 0, 12, 160, 16)).position(-10f, this.lockPick.posY).alpha(0f));
		this.leftPickPart = this.addSprite(new Sprite(new TextureInfo(0, 0, 0, 12, 160, 16)).position(0f, this.lockPick.posY).rotation(-30f, -10f, this.lockPick.posY + 13f).alpha(0f));
	}

	public static final ResourceLocation DEFAULT_LOCK_TEXTURE = Locks.id("textures/gui/iron_lock.png");
	public static final ResourceLocation DEFAULT_PICK_TEXTURE = Locks.id("textures/gui/iron_lock_pick.png");

	public static ResourceLocation getTextureFor(ItemStack stack)
	{
		return getTextureFor(stack, DEFAULT_LOCK_TEXTURE);
	}

	public static ResourceLocation getTextureFor(ItemStack stack, ResourceLocation fallback)
	{
		ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
		ResourceLocation tex = ResourceLocation.fromNamespaceAndPath(key.getNamespace(), "textures/gui/" + key.getPath() + ".png");
		try
		{
			if (Minecraft.getInstance().getResourceManager().getResource(tex).isPresent())
				return tex;
		}
		catch (Exception ignored) {}
		return fallback;
	}

	public Sprite addSprite(Sprite sprite)
	{
		this.sprites.add(sprite);
		return sprite;
	}

	@Override
	public boolean isPauseScreen()
	{
		return false;
	}

	// The 1.20.1 render override only called renderBackground before super. AbstractContainerScreen#render
	// does that itself now, so the override is gone rather than blurring the background twice.

	@Override
	protected void renderBg(GuiGraphics guiGraphics, float partialTick, int mouseX, int mouseY)
	{
		// idk why, but partialTick looks laggy AF... Use the frame delta instead! (getFrameTime is gone in
		// 1.21.1; DeltaTracker#getGameTimeDeltaPartialTick is the same number.)
		guiGraphics.flush();
		float pt = this.minecraft.getTimer().getGameTimeDeltaPartialTick(true);
		int cornerX = (this.width - this.imageWidth) / 2;
		int cornerY = (this.height - this.imageHeight) / 2;

		PoseStack mtx = guiGraphics.pose();

		mtx.pushPose();
		mtx.translate(cornerX, cornerY, 0f);
		mtx.scale(2f, 2f, 2f);

		// Draw lock body using GuiGraphics.blit (compatible with rendering optimization mods)
		FRONT_WALL_TEX.draw(guiGraphics, this.lockTex, 0f, 0f, 1f);
		for(int a = 0; a < this.length; ++a)
		{
			COLUMN_TEX.draw(guiGraphics, this.lockTex, FRONT_WALL_TEX.width + a * (COLUMN_TEX.width + INNER_WALL_TEX.width), 0f, 1f);
			if(a != this.length - 1)
				INNER_WALL_TEX.draw(guiGraphics, this.lockTex, FRONT_WALL_TEX.width + COLUMN_TEX.width + a * (COLUMN_TEX.width + INNER_WALL_TEX.width), 0f, 1f);
		}
		BACK_WALL_TEX.draw(guiGraphics, this.lockTex, this.length * (COLUMN_TEX.width + INNER_WALL_TEX.width), 0f, 1f);
		HANDLE_TEX.draw(guiGraphics, this.lockTex, BACK_WALL_TEX.width + this.length * (COLUMN_TEX.width + INNER_WALL_TEX.width), 2f, 1f);

		// Draw sprites — each gets its own texture to avoid mid-batch texture switches
		for(Sprite sprite : this.sprites)
		{
			ResourceLocation tex = (sprite == this.lockPick || sprite == this.leftPickPart || sprite == this.rightPickPart) ? this.pickTex : this.lockTex;
			sprite.draw(guiGraphics, tex, pt);
		}

		mtx.popPose();
	}

	@Override
	protected void renderLabels(GuiGraphics guiGraphics, int mouseX, int mouseY)
	{
		// Without shadow
		guiGraphics.drawString(this.font, this.title, 0, -this.font.lineHeight, 0xffffff, false);
		if(this.getMenu().isOpen())
			guiGraphics.drawString(this.font, HINT, (int) ((this.imageWidth - this.font.width(HINT)) / 2f), this.imageHeight + 10, 0xffffff, false);
	}

	@Override
	protected void containerTick()
	{
		super.containerTick();
		for(Sprite sprite : this.sprites)
			sprite.update();
		if(!this.frozen)
			this.boundLockPick();
		if(this.pendingSequence != 0 && ++this.pendingTicks > RESPONSE_TIMEOUT_TICKS)
		{
			this.pendingTicks = 0;
			PacketDistributor.sendToServer(new TryPinPayload(this.getMenu().containerId, this.pendingSequence, (byte) this.currPin));
		}
		this.updatePickParts();
	}

	protected void updatePickParts()
	{
		this.rightPickPart.posY = this.lockPick.posY;
		// Clamp tex.width to canvas so long locks (posX > -10) don't overflow
		// into negative startX and smear the full pick texture (ghost bug).
		int rawRightWidth = 10 + (int) this.lockPick.posX + this.lockPick.tex.width;
		int canvasWidth = this.rightPickPart.tex.canvasWidth;
		int rightWidth = Mth.clamp(rawRightWidth, 0, canvasWidth);
		this.rightPickPart.tex.width = rightWidth;
		this.rightPickPart.tex.startX = canvasWidth - rightWidth;
		this.rightPickPart.posX = -10 + Math.max(0, rawRightWidth - canvasWidth);

		this.leftPickPart.posY = this.lockPick.posY;
		this.leftPickPart.tex.width = this.rightPickPart.tex.startX;
		this.leftPickPart.posX = -10 - this.leftPickPart.tex.width;
	}

	protected void boundLockPick()
	{
		this.lockPick.posX = 10 - LOCK_PICK_TEX.width + Mth.clamp(this.lockPick.posX - 10 + LOCK_PICK_TEX.width, 0, (this.length - 1) * (COLUMN_TEX.width + INNER_WALL_TEX.width));
	}

	@Override
	public boolean keyPressed(int key, int scan, int modifier)
	{
		if(this.frozen)
			return super.keyPressed(key, scan, modifier);;
		if(key == this.minecraft.options.keyLeft.getKey().getValue())
			this.lockPick.speedX = -4;
		else if(key == this.minecraft.options.keyRight.getKey().getValue())
			this.lockPick.speedX = 4;
		else if(key == this.minecraft.options.keyUp.getKey().getValue() && !this.lockPick.isExecuting() && this.pullPin(this.getSelectedPin()))
			this.lockPick.execute(MoveAction.at(0f, -2.5f).time(3), MoveAction.at(0f, 2.5f).time(3));
		return super.keyPressed(key, scan, modifier);
	}

	@Override
	public boolean keyReleased(int key, int scan, int modifier)
	{
		if(this.frozen)
			return super.keyReleased(key, scan, modifier);
		if(key == this.minecraft.options.keyLeft.getKey().getValue() || key == this.minecraft.options.keyRight.getKey().getValue())
			this.lockPick.speedX = 0;
		return super.keyReleased(key, scan, modifier);
	}

	protected int getSelectedPin()
	{
		return (int) ((this.lockPick.posX - 10 + LOCK_PICK_TEX.width) / (COLUMN_TEX.width + INNER_WALL_TEX.width) + 0.5f);
	}

	protected boolean pullPin(int pin)
	{
		if(this.pins[pin])
			return false;
		// Exactly one attempt may be in flight: a second one could only be resolved against a result the server
		// has not produced yet.
		if(this.pendingSequence != 0)
			return false;
		this.currPin = pin;
		this.pendingSequence = this.nextSequence++;
		this.pendingTicks = 0;
		PacketDistributor.sendToServer(new TryPinPayload(this.getMenu().containerId, this.pendingSequence, (byte) pin));
		return true;
	}

	public boolean acceptsResult(int sequence, int pin, int progress, boolean terminal)
	{
		return progress >= 0 && progress <= this.pins.length
			&& ((terminal && pin == -1) || (this.pendingSequence != 0 && sequence == this.pendingSequence && pin == this.currPin));
	}

	public void handlePin(int sequence, int pin, int progress, boolean correct, boolean reset, boolean terminal)
	{
		if(terminal && sequence != this.pendingSequence)
		{
			// The session was ended server-side (target or dimension no longer checks out); stop accepting input.
			this.pendingSequence = 0;
			this.frozen = true;
			return;
		}
		// A result that does not name the outstanding request belongs to an attempt this screen has moved past.
		if(sequence != this.pendingSequence)
			return;
		this.pendingSequence = 0;
		// The pin and the progress are the server's, not the local animation timer's.
		if(pin >= 0 && pin < this.pins.length)
			this.currPin = pin;
		this.pinTumblers[this.currPin].execute(MoveAction.at(0f, -6f).time(2), MoveAction.at(0f, 6f).time(2));
		this.upperPins[this.currPin].execute(MoveAction.at(0f, -6f).time(2));
		if(correct)
		{
			this.pins[this.currPin] = true;
			this.upperPins[this.currPin].execute(MoveAction.to(this.upperPins[this.currPin], this.upperPins[this.currPin].posX, 29, 2));
		}
		else
			this.upperPins[this.currPin].execute(MoveAction.at(0f, 6f).time(2));
		// progress == 0 IS the reset, authoritatively; the flag only picks which failure animation plays.
		if(progress == 0 && reset)
		{
			if(this.mode == LockPickingMode.ITEMLESS)
				this.resetIntact();
			else
				this.reset();
		}
		if(terminal)
			this.frozen = true;
	}

	// Shared by both failure animations so they cannot drift apart.
	protected void clearSolvedPins()
	{
		this.lockPick.speedX = 0;
		//this.lockPick.reset();
		for(int a = 0; a < this.pins.length; ++a)
			if(this.pins[a])
			{
				this.pins[a] = false;
				this.upperPins[a].execute(MoveAction.to(this.upperPins[a], this.upperPins[a].posX, this.pinTumblers[a].posY - UPPER_PIN_TEX.height, 2));
			}
	}

	// An itemless miss drops the solved pins, but nothing broke, so the tool is withdrawn and re-inserted
	// intact rather than snapping in half.
	public void resetIntact()
	{
		this.clearSolvedPins();
		this.frozen = true;
		this.resetPick();
	}

	// A physical pick actually broke: split it and slide the replacement in.
	public void reset()
	{
		this.clearSolvedPins();
		this.lockPick.alpha(0f);
		this.rightPickPart.alpha(1f).execute(WaitAction.ticks(10), FadeAction.to(this.rightPickPart, 0f, 4));
		this.leftPickPart.alpha(1f).execute(WaitAction.ticks(10), FadeAction.to(this.leftPickPart, 0f, 4).then(resetPickCb));
		this.frozen = true;
	}

	public void resetPick()
	{
		// Itemless sessions have no item to look up, so the default pick art is the virtual tool.
		this.pickTex = this.mode == LockPickingMode.ITEMLESS
			? DEFAULT_PICK_TEXTURE
			: getTextureFor(Minecraft.getInstance().player.getItemInHand(this.hand), DEFAULT_PICK_TEXTURE);
		this.lockPick.position(-22 - LOCK_PICK_TEX.width, this.lockPick.posY).alpha(1f).execute(AccelerateAction.to(32f, 0f, 4, false).then(unfreezeCb));
	}
}
