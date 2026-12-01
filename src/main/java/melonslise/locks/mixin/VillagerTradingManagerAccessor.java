package melonslise.locks.mixin;

import net.neoforged.neoforge.common.VillagerTradingManager;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = VillagerTradingManager.class, remap = false)
public interface VillagerTradingManagerAccessor
{
	@Invoker("loadTrades")
	static void locks$reloadTrades(TagsUpdatedEvent event)
	{
		throw new AssertionError("Mixin invoker was not applied");
	}
}
