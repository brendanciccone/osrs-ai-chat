package com.aichat;

import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.List;
import net.runelite.api.Client;
import net.runelite.api.Quest;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** The character note sent with a message when the player shares their character. */
public class CharacterInfoTest
{
	@Test
	public void characterInfoReadsLikeANote()
	{
		String s = CharacterInfo.format("Zezima", CharacterInfo.accountType(1), 126, 2277, List.of("Attack 99", "Sailing 1"),
			300, List.of("Dragon Slayer I"), Collections.emptyList());
		assertTrue(s, s.startsWith("[Character: Zezima, an ironman, combat level 126, total level 2277. "
			+ "Levels: Attack 99, Sailing 1."));
		assertTrue(s, s.contains("Quests completed (1): Dragon Slayer I."));
		assertTrue(s, s.endsWith("Quests in progress: none.]"));
	}

	@Test
	public void questsInProgressAreTheStartedOnes()
	{
		// The game's quest script answers 1 for a quest not started, 2 for a finished one and 0 for the rest.
		int[] stack = new int[1];
		Client client = (Client) Proxy.newProxyInstance(Client.class.getClassLoader(), new Class<?>[]{Client.class},
			(self, method, args) ->
			{
				if ("getIntStack".equals(method.getName()))
				{
					return stack;
				}
				assertEquals("runScript", method.getName());
				int quest = (int) ((Object[]) args[0])[1];
				stack[0] = quest == Quest.COOKS_ASSISTANT.getId() ? 0 : quest == Quest.DRAGON_SLAYER_I.getId() ? 2 : 1;
				return null;
			});
		assertEquals(List.of("Cook's Assistant"), CharacterInfo.questsInProgress(client));
	}

	@Test
	public void theAccountTypeIsLeftOutWhenItIsntKnown()
	{
		assertEquals("a regular account (not an ironman)", CharacterInfo.accountType(0));
		assertEquals("an unranked group ironman", CharacterInfo.accountType(6));
		assertNull(CharacterInfo.accountType(7));
		String s = CharacterInfo.format("Zezima", null, 3, 32, List.of("Attack 1"), 0, Collections.emptyList(),
			List.of("Cook's Assistant"));
		assertTrue(s, s.startsWith("[Character: Zezima, combat level 3, total level 32."));
		assertTrue(s, s.contains("Quests completed (0): none. Quests in progress: Cook's Assistant.]"));
	}
}
