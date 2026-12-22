package com.aichat;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.math.BigDecimal;
import java.math.RoundingMode;
import net.runelite.api.Experience;
import static com.aichat.ToolSupport.number;
import static com.aichat.ToolSupport.property;
import static com.aichat.ToolSupport.schema;

/**
 * The xp_calculator tool: the XP between two levels, and how many actions that takes. Models get this arithmetic wrong.
 * Pure sums from RuneLite's own XP table: it reads nothing of the player's and sends nothing anywhere, so it's always
 * offered and leaves no line over the reply.
 */
final class XpCalculator
{
	static final String XP_CALCULATOR = "xp_calculator";
	private static final BigDecimal MIN_XP_PER_ACTION = new BigDecimal("0.1");
	private static final BigDecimal MAX_XP_PER_ACTION = BigDecimal.valueOf(Experience.MAX_SKILL_XP);
	/** Not given. Not -1, which a model could give: that's refused like any other bad number. */
	private static final int NONE = Integer.MIN_VALUE;

	private XpCalculator()
	{
	}

	/** Always the same: it's part of the prompt the provider caches. */
	static ChatApi.ToolSpec spec()
	{
		JsonObject p = new JsonObject();
		p.add("start_level", property("integer", "The level to start from (1 to " + Experience.MAX_VIRT_LEVEL
			+ "), counted from its first XP. Give this or start_xp."));
		p.add("start_xp", property("integer", "The exact XP to start from, if known; used instead of start_level."));
		p.add("target_level", property("integer", "The level to reach (1 to " + Experience.MAX_VIRT_LEVEL
			+ "; above 99 is virtual). Give this or target_xp."));
		p.add("target_xp", property("integer", "The XP to reach; used instead of target_level."));
		p.add("xp_per_action", property("number", "Optional: XP for one action (a kill, a bone, a log), for how "
			+ "many it takes."));
		return new ChatApi.ToolSpec(XP_CALCULATOR,
			"Work out the XP needed between two levels or XP amounts in a skill, and how many actions that takes. Use it "
				+ "instead of doing the sums yourself.", schema(p));
	}

	/** A bad number the model gave: the message says what it should be. */
	private static final class BadInput extends Exception
	{
		BadInput(String message)
		{
			super(message);
		}
	}

	static ChatApi.ToolResult run(JsonObject input)
	{
		try
		{
			int start = xp(input, "start");
			int target = xp(input, "target");
			BigDecimal each = xpPerAction(input);
			return ChatApi.ToolResult.ok(text(start, target, each));
		}
		catch (BadInput e)
		{
			return ChatApi.ToolResult.error(e.getMessage());
		}
	}

	private static String text(int start, int target, BigDecimal each)
	{
		String route = "From " + describe(start) + " to " + describe(target) + ": ";
		if (target <= start)
		{
			return route + "already there, no XP needed.";
		}
		int needed = target - start;
		String out = route + number(needed) + " XP needed.";
		if (each != null)
		{
			long actions = BigDecimal.valueOf(needed).divide(each, 0, RoundingMode.CEILING).longValueExact();
			out += " At " + each.stripTrailingZeros().toPlainString() + " XP each: " + number(actions)
				+ (actions == 1 ? " action." : " actions.");
		}
		return out;
	}

	/** "level 70 (737,627 XP)". */
	private static String describe(int xp)
	{
		int level = Experience.getLevelForXp(xp);
		return (level > Experience.MAX_REAL_LEVEL ? "virtual level " : "level ") + level + " (" + number(xp) + " XP)";
	}

	/**
	 * {@code which}_xp, or else the first XP of {@code which}_level.
	 * 0 XP counts only when no level is given: some models fill in every field.
	 */
	private static int xp(JsonObject input, String which) throws BadInput
	{
		int xp = whole(input, which + "_xp", 0, Experience.MAX_SKILL_XP);
		if (xp > 0)
		{
			return xp;
		}
		int level = whole(input, which + "_level", 1, Experience.MAX_VIRT_LEVEL);
		if (level != NONE)
		{
			return Experience.getXpForLevel(level);
		}
		if (xp == NONE)
		{
			throw new BadInput(XP_CALCULATOR + " needs " + which + "_level or " + which + "_xp.");
		}
		return xp;
	}

	private static int whole(JsonObject input, String key, int min, int max) throws BadInput
	{
		long n = ToolSupport.whole(input, key, NONE);
		if (n != NONE && (n < min || n > max))
		{
			throw new BadInput(key + " must be a whole number from " + min + " to " + max + ".");
		}
		return (int) n;
	}

	/** Null when it isn't given. */
	private static BigDecimal xpPerAction(JsonObject input) throws BadInput
	{
		JsonElement e = input == null ? null : input.get("xp_per_action");
		if (e == null || e.isJsonNull())
		{
			return null;
		}
		try
		{
			BigDecimal each = e.isJsonPrimitive() ? e.getAsBigDecimal() : BigDecimal.ZERO;
			if (each.compareTo(MIN_XP_PER_ACTION) >= 0 && each.compareTo(MAX_XP_PER_ACTION) <= 0)
			{
				return each;
			}
		}
		catch (NumberFormatException ex)
		{
			// Not a number: said below.
		}
		throw new BadInput("xp_per_action must be a number from " + MIN_XP_PER_ACTION + " to " + MAX_XP_PER_ACTION + ".");
	}
}
