package melonslise.locks.common.steel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;

import melonslise.locks.Locks;
import melonslise.locks.common.steel.NativeSteelCondition.Query;

/**
 * The JSON form of the {@code locks:steel} recipe condition.
 *
 * The field name and the four accepted values are inherited verbatim from 1.20.1, because the shipped condition
 * files were written against them and a renamed value would not fail loudly -- the condition would simply stop
 * loading its recipe, and the steel recipes would quietly vanish. A value nobody recognises has to come back as a
 * codec error rather than an exception, so a bad datapack is reported rather than aborting recipe parsing.
 */
public class NativeSteelConditionCodecTest
{
	private static JsonObject json(String query)
	{
		return JsonParser.parseString("{\"query\":\"" + query + "\"}").getAsJsonObject();
	}

	private static DataResult<NativeSteelCondition> parse(JsonObject json)
	{
		return NativeSteelCondition.CODEC.codec().parse(JsonOps.INSTANCE, json);
	}

	@Test
	void everyQueryRoundTripsThroughJson()
	{
		for(Query query : Query.values())
		{
			JsonObject encoded = NativeSteelCondition.CODEC.codec()
				.encodeStart(JsonOps.INSTANCE, new NativeSteelCondition(query)).getOrThrow().getAsJsonObject();
			assertEquals(query.getSerializedName(), encoded.get("query").getAsString());
			assertEquals("locks:steel(" + query.getSerializedName() + ")", parse(encoded).getOrThrow().toString());
		}
	}

	@Test
	void theShippedValueNamesStillParse()
	{
		// The literals the datapack files actually contain, spelled out rather than derived, so renaming an enum
		// constant shows up here instead of in a silently unloaded recipe.
		assertEquals(Query.NATIVE_INGOT, parseQuery("native_ingot"));
		assertEquals(Query.NATIVE_NUGGET, parseQuery("native_nugget"));
		assertEquals(Query.NATIVE_ORE, parseQuery("native_ore"));
		assertEquals(Query.STEEL_AVAILABLE, parseQuery("steel_available"));
	}

	@Test
	void anUnknownQueryIsAnErrorRatherThanAnException()
	{
		assertTrue(parse(json("native_unobtanium")).error().isPresent());
		assertTrue(parse(json("")).error().isPresent());
	}

	@Test
	void aMissingQueryFieldIsAnError()
	{
		assertTrue(parse(new JsonObject()).error().isPresent());
	}

	@Test
	void theConditionKeepsItsRegisteredName()
	{
		assertEquals(Locks.ID, NativeSteelCondition.NAME.getNamespace());
		assertEquals("steel", NativeSteelCondition.NAME.getPath());
	}

	private static Query parseQuery(String raw)
	{
		return Query.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("\"" + raw + "\"")).getOrThrow();
	}
}
