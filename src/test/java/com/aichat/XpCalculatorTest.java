package com.aichat;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** The XP calculator: its sums, and what it says to numbers that make no sense. */
public class XpCalculatorTest
{
	private static ChatApi.ToolResult run(String json)
	{
		return XpCalculator.run(new Gson().fromJson(json, JsonObject.class));
	}

	private static void says(String expected, String json)
	{
		ChatApi.ToolResult r = run(json);
		assertEquals(expected, r.content);
		assertEquals(false, r.error);
	}

	@Test
	public void sums()
	{
		says("From level 1 (0 XP) to level 99 (13,034,431 XP): 13,034,431 XP needed.",
			"{\"start_level\":1,\"target_level\":99}");
		// Part of an action is still an action: 3,234,667 / 252 = 12,835.98...
		says("From level 70 (737,627 XP) to level 87 (3,972,294 XP): 3,234,667 XP needed. At 252 XP each: 12,836 actions.",
			"{\"start_level\":70,\"target_level\":87,\"xp_per_action\":252}");
		says("From level 1 (0 XP) to level 2 (83 XP): 83 XP needed. At 16.6 XP each: 5 actions.",
			"{\"start_xp\":0,\"target_level\":2,\"xp_per_action\":16.60}");
		says("From level 1 (82 XP) to level 2 (83 XP): 1 XP needed. At 5 XP each: 1 action.",
			"{\"start_xp\":82,\"target_xp\":83,\"xp_per_action\":\"5\"}");
	}

	@Test
	public void theExactXpWinsAndHighLevelsAreVirtual()
	{
		says("From level 1 (10 XP) to virtual level 126 (200,000,000 XP): 199,999,990 XP needed.",
			"{\"start_level\":50,\"start_xp\":10,\"target_xp\":200000000}");
		says("From level 99 (13,034,431 XP) to level 70 (737,627 XP): already there, no XP needed.",
			"{\"start_level\":99,\"target_level\":70,\"xp_per_action\":10}");
	}

	/** Some models fill in the fields they don't use with 0. */
	@Test
	public void noXpDoesNotReplaceALevel()
	{
		String expected = "From level 70 (737,627 XP) to level 80 (1,986,068 XP): 1,248,441 XP needed.";
		says(expected, "{\"start_level\":70,\"start_xp\":0,\"target_level\":80,\"target_xp\":0}");
		says(expected, "{\"start_level\":70,\"start_xp\":0,\"target_level\":80}");
	}

	private static void refuses(String expected, String json)
	{
		ChatApi.ToolResult r = run(json);
		assertTrue(r.content, r.error);
		assertEquals(expected, r.content);
	}

	@Test
	public void badNumbersAreExplained()
	{
		refuses("xp_calculator needs start_level or start_xp.", "{\"target_level\":99}");
		assertTrue(XpCalculator.run(null).error);
		refuses("target_level must be a whole number from 1 to 126.", "{\"start_level\":1,\"target_level\":127}");
		refuses("target_level must be a whole number from 1 to 126.", "{\"start_level\":1,\"target_level\":\"max\"}");
		refuses("start_xp must be a whole number from 0 to 200000000.", "{\"start_xp\":-5,\"target_level\":9}");
		refuses("target_xp must be a whole number from 0 to 200000000.",
			"{\"start_level\":70,\"target_level\":80,\"target_xp\":-1}");
		refuses("start_level must be a whole number from 1 to 126.", "{\"start_level\":-1,\"target_level\":9}");
		String each = "xp_per_action must be a number from 0.1 to 200000000.";
		for (String bad : new String[]{"0", "-3", "\"lots\"", "[]", "1e-99999", "1e99999"})
		{
			refuses(each, "{\"start_level\":1,\"target_level\":2,\"xp_per_action\":" + bad + "}");
		}
	}
}
