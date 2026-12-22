package com.aichat;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import net.runelite.api.Menu;
import net.runelite.api.MenuAction;
import net.runelite.api.MenuEntry;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.WidgetUtil;
import net.runelite.client.util.Text;

/**
 * "Ask AI" in the game's right-click menu: on anything with an Examine option (items, NPCs, scenery) and on the quests in
 * the quest list. Other players have no Examine, so their names are never picked up. Client thread only.
 */
final class AskMenu
{
	static final String OPTION = "Ask AI";
	private static final String EXAMINE = "Examine";
	/** After an NPC's name: "Goblin  (level-2)". */
	private static final Pattern LEVEL = Pattern.compile("\\s*\\(level-\\d+\\)$");
	/** After a pile of ground items, from RuneLite's Ground Items plugin: "Coins x 25". */
	private static final Pattern PILE = Pattern.compile(" x \\d+$");
	/** The game's menus take no more in a submenu. */
	private static final int MAX_NAMES = 64;

	private AskMenu()
	{
	}

	/**
	 * Adds one line to {@code menu}, just above Cancel: "Ask AI" with the thing's name, or, when the click was on several
	 * things, a submenu of their names. Nothing when there's nothing to ask about. {@code ask} gets the name clicked.
	 */
	static void addTo(Menu menu, Consumer<String> ask)
	{
		List<String> names = names(menu.getMenuEntries());
		if (names.isEmpty())
		{
			return;
		}
		MenuEntry entry = menu.createMenuEntry(1).setOption(OPTION).setType(MenuAction.RUNELITE);
		if (names.size() == 1)
		{
			String name = names.get(0);
			entry.setTarget("<col=ff9040>" + name + "</col>").onClick(e -> ask.accept(name));
			return;
		}
		entry.setTarget("");
		Menu things = entry.createSubMenu();
		for (String name : names)
		{
			// Each goes in at the bottom, under the ones before it.
			things.createMenuEntry(0).setOption(name).setTarget("").setType(MenuAction.RUNELITE).onClick(e -> ask.accept(name));
		}
	}

	/** What the menu's first entries are about, each once, from the top of the menu (the end of the array) down. */
	static List<String> names(MenuEntry[] entries)
	{
		Set<String> names = new LinkedHashSet<>();
		for (int i = entries.length - 1; i >= 0 && names.size() < MAX_NAMES; i--)
		{
			String name = name(entries[i]);
			if (name != null)
			{
				names.add(name);
			}
		}
		return new ArrayList<>(names);
	}

	/** The name of what {@code entry} examines, or the quest it's for; null for any other entry. */
	private static String name(MenuEntry entry)
	{
		if (entry.getTarget() == null || !examines(entry) && !onQuestList(entry))
		{
			return null;
		}
		String name = Text.removeTags(entry.getTarget()).replace('\u00A0', ' ').trim();
		if (entry.getType() == MenuAction.EXAMINE_NPC)
		{
			name = LEVEL.matcher(name).replaceFirst("");
		}
		else if (entry.getType() == MenuAction.EXAMINE_ITEM_GROUND)
		{
			name = PILE.matcher(name).replaceFirst("");
		}
		return name.isEmpty() ? null : name;
	}

	private static boolean examines(MenuEntry entry)
	{
		switch (entry.getType())
		{
			case EXAMINE_NPC:
			case EXAMINE_OBJECT:
			case EXAMINE_ITEM_GROUND:
				return true;
			case CC_OP:
			case CC_OP_LOW_PRIORITY:
				// Items in the inventory, the bank and other interfaces.
				return EXAMINE.equals(entry.getOption());
			default:
				return false;
		}
	}

	private static boolean onQuestList(MenuEntry entry)
	{
		return (entry.getType() == MenuAction.CC_OP || entry.getType() == MenuAction.CC_OP_LOW_PRIORITY)
			&& WidgetUtil.componentToInterface(entry.getParam1()) == InterfaceID.QUESTLIST;
	}
}
