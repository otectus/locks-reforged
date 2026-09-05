package melonslise.locks;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;

@Mod(Locks.ID)
public final class Locks
{
	public static final String ID = "locks";

	public static final Logger LOGGER = LogManager.getLogger();

	public Locks(IEventBus modBus, ModContainer container)
	{
		LOGGER.info("Locks Reforged NeoForge port skeleton");
		// Phase 1: LocksBlocks.register(modBus) etc.
		// Phase 6: container.registerConfig(...)
	}
}
