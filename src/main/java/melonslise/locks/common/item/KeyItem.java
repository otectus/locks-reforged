package melonslise.locks.common.item;

import java.util.List;

import javax.annotation.Nullable;

import melonslise.locks.Locks;
import melonslise.locks.common.key.Credential;
import melonslise.locks.common.key.KeyCredentials;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * A key. It opens the locks whose credential it carries, which only the key recipe gives it. A key without one (from
 * {@code /give} or a creative tab) is unpaired and opens nothing; it never picks up a random credential on its own.
 */
public class KeyItem extends LockingItem
{
	public KeyItem(Properties props)
	{
		super(props);
	}

	@OnlyIn(Dist.CLIENT)
	@Override
	public void appendHoverText(ItemStack stack, @Nullable Level world, List<Component> lines, TooltipFlag flag)
	{
		super.appendHoverText(stack, world, lines, flag);
		if(KeyCredentials.read(stack).status() == Credential.Status.MISSING)
			lines.add(Component.translatable(Locks.ID + ".tooltip.unpaired_key").withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
	}
}
