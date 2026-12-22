package com.aichat;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import net.runelite.api.Menu;
import net.runelite.api.MenuAction;
import net.runelite.api.MenuEntry;
import net.runelite.api.gameval.InterfaceID;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** "Ask AI" in the right-click menu: what it's offered on, by what name, and that it adds one line at most. */
public class AskMenuTest
{
	/** A menu entry that remembers what's set on it. */
	private static final class Entry
	{
		String option = "";
		String target = "";
		MenuAction type;
		int param1;
		Consumer<MenuEntry> click;
		FakeMenu sub;
		final MenuEntry api = (MenuEntry) Proxy.newProxyInstance(MenuEntry.class.getClassLoader(),
			new Class<?>[]{MenuEntry.class}, (self, method, args) ->
			{
				switch (method.getName())
				{
					case "getOption":
						return option;
					case "getTarget":
						return target;
					case "getType":
						return type;
					case "getParam1":
						return param1;
					case "setOption":
						option = (String) args[0];
						return self;
					case "setTarget":
						target = (String) args[0];
						return self;
					case "setType":
						type = (MenuAction) args[0];
						return self;
					case "onClick":
						@SuppressWarnings("unchecked")
						Consumer<MenuEntry> c = (Consumer<MenuEntry>) args[0];
						click = c;
						return self;
					case "createSubMenu":
						sub = new FakeMenu();
						return sub.api;
					default:
						throw new UnsupportedOperationException(method.getName());
				}
			});
	}

	private static final class FakeMenu
	{
		/** As the game keeps them: the last is at the top. */
		final List<Entry> entries = new ArrayList<>();
		final Menu api = (Menu) Proxy.newProxyInstance(Menu.class.getClassLoader(), new Class<?>[]{Menu.class},
			(self, method, args) ->
			{
				if ("getMenuEntries".equals(method.getName()))
				{
					return entries.stream().map(e -> e.api).toArray(MenuEntry[]::new);
				}
				if ("createMenuEntry".equals(method.getName()))
				{
					Entry e = new Entry();
					entries.add((int) args[0], e);
					return e.api;
				}
				throw new UnsupportedOperationException(method.getName());
			});
	}

	private final List<String> asked = new ArrayList<>();

	private static Entry entry(MenuAction type, String option, String target)
	{
		Entry e = new Entry();
		e.type = type;
		e.option = option;
		e.target = target;
		return e;
	}

	/** The entries from the top of the menu down, with Cancel under them, after Ask AI had its turn. */
	private FakeMenu menu(Entry... fromTheTop)
	{
		FakeMenu menu = new FakeMenu();
		menu.entries.addAll(Arrays.asList(fromTheTop));
		menu.entries.add(entry(MenuAction.CANCEL, "Cancel", ""));
		Collections.reverse(menu.entries);
		AskMenu.addTo(menu.api, asked::add);
		return menu;
	}

	private void asks(String name, Entry on)
	{
		asked.clear();
		FakeMenu menu = menu(on);
		assertEquals(3, menu.entries.size());
		Entry ask = menu.entries.get(1);
		assertEquals("Ask AI", ask.option);
		assertEquals("<col=ff9040>" + name + "</col>", ask.target);
		assertEquals(MenuAction.RUNELITE, ask.type);
		assertNull(ask.sub);
		ask.click.accept(ask.api);
		assertEquals(Collections.singletonList(name), asked);
	}

	@Test
	public void offeredOnWhatCanBeExaminedAndOnQuests()
	{
		asks("Goblin", entry(MenuAction.EXAMINE_NPC, "Examine", "<col=ffff00>Goblin<col=ff00>  (level-2)"));
		asks("Bank booth", entry(MenuAction.EXAMINE_OBJECT, "Examine", "<col=ffff>Bank booth"));
		asks("Coins", entry(MenuAction.EXAMINE_ITEM_GROUND, "Examine", "<col=ff9040>Coins x 25"));
		// A dose or a charge is part of the name.
		asks("Prayer potion(4)", entry(MenuAction.CC_OP_LOW_PRIORITY, "Examine", "<col=ff9040>Prayer potion(4)</col>"));
		Entry quest = entry(MenuAction.CC_OP, "Read journal:", "<col=ff9040>Cook's Assistant</col>");
		quest.param1 = InterfaceID.QUESTLIST << 16 | 7;
		asks("Cook's Assistant", quest);
	}

	@Test
	public void neverOnPlayersOrPlainOptions()
	{
		assertEquals(4, menu(entry(MenuAction.PLAYER_SECOND_OPTION, "Follow", "<col=ffffff>Zezima<col=ff00>  (level-126)"),
			entry(MenuAction.CC_OP, "Withdraw-1", "<col=ff9040>Shark</col>"),
			entry(MenuAction.WALK, "Walk here", "")).entries.size());
		Entry noQuest = entry(MenuAction.CC_OP, "Sort", "");
		noQuest.param1 = InterfaceID.QUESTLIST << 16 | 7;
		assertEquals(2, menu(noQuest).entries.size());
	}

	@Test
	public void aPileOfManyThingsKeepsToWhatASubmenuCanHold()
	{
		Entry[] pile = new Entry[70];
		for (int i = 0; i < pile.length; i++)
		{
			pile[i] = entry(MenuAction.EXAMINE_ITEM_GROUND, "Examine", "Item " + i);
		}
		List<Entry> things = menu(pile).entries.get(1).sub.entries;
		assertEquals(64, things.size());
		assertEquals("from the top of the menu", "Item 0", things.get(63).option);
	}

	@Test
	public void severalThingsShareOneLine()
	{
		FakeMenu menu = menu(entry(MenuAction.EXAMINE_NPC, "Examine", "Goblin (level-2)"),
			entry(MenuAction.EXAMINE_NPC, "Examine", "Goblin (level-5)"),
			entry(MenuAction.EXAMINE_ITEM_GROUND, "Examine", "Bones"));
		assertEquals("one line more", 5, menu.entries.size());
		List<Entry> things = menu.entries.get(1).sub.entries;
		// In the order they have in the menu itself, each once.
		assertEquals(2, things.size());
		assertEquals("Goblin", things.get(1).option);
		assertEquals("Bones", things.get(0).option);
		things.get(0).click.accept(things.get(0).api);
		assertEquals(Collections.singletonList("Bones"), asked);
	}
}
