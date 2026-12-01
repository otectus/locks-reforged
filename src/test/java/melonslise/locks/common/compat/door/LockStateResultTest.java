package melonslise.locks.common.compat.door;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;

import org.junit.jupiter.api.Test;

/**
 * The close contract: only SUCCESS and ALREADY_CLOSED let a caller commit a lock, consume an item or report success.
 * Every failure outcome of door resolution maps to a failure, never to a success.
 */
public class LockStateResultTest
{
	@Test
	void onlyAVerifiedCloseCounts()
	{
		for(LockStateResult result : LockStateResult.values())
			assertEquals(result == LockStateResult.SUCCESS || result == LockStateResult.ALREADY_CLOSED, result.succeeded(), result.id);
	}

	@Test
	void unresolvedDoorsNeverBecomeASuccess()
	{
		for(DoorOutcome outcome : EnumSet.complementOf(EnumSet.of(DoorOutcome.RESOLVED, DoorOutcome.NOT_APPLICABLE)))
			assertFalse(LockStateResult.fromOutcome(outcome).succeeded(), outcome.id);
		assertTrue(LockStateResult.fromOutcome(DoorOutcome.RESOLVED).succeeded());
	}

	@Test
	void everyFailureExplainsItself()
	{
		for(LockStateResult result : LockStateResult.values())
			if(!result.succeeded())
				assertTrue(result.messageKey().startsWith("locks.status.door."), result.id);
		for(DoorOutcome outcome : DoorOutcome.values())
			assertTrue(outcome.messageKey().startsWith("locks.status.door."), outcome.id);
	}
}
