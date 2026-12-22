package com.aichat;

import java.awt.BorderLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.border.EmptyBorder;
import javax.swing.text.StyleConstants;

/**
 * What a chat with no messages yet shows, as chat apps do: a question in the middle, and a few ways to start. A starter
 * only fills the input box, never sends: sending costs the player money, so they always press Send themselves.
 */
final class EmptyChat extends JPanel
{
	/** What of the player's own a starter can fill in, when they share their character. */
	enum Detail
	{
		SLAYER_TASK, QUESTS
	}

	/** More quests in progress than this, and naming them all says little: the player types the one they mean. */
	private static final int MAX_QUESTS = 3;

	/** A way to start: the words on its chip, and what it puts in the input box. */
	static final class Starter
	{
		final String label;
		/** Ends with a space where the player carries on typing, unless it's a whole question. */
		final String text;
		/** Null when there's nothing of the player's to fill in. */
		final Detail detail;

		Starter(String label, String text, Detail detail)
		{
			this.label = label;
			this.text = text;
			this.detail = detail;
		}
	}

	static final List<Starter> STARTERS = Collections.unmodifiableList(Arrays.asList(
		new Starter("What should I train next?", "What should I train next?", null),
		new Starter("Price check an item", "How much is ", null),
		new Starter("Plan my Slayer task", "Help me plan my Slayer task: ", Detail.SLAYER_TASK),
		new Starter("Help with a quest", "Help me with the quest ", Detail.QUESTS)));

	final List<FlatButton> chips = new ArrayList<>();

	/** The Slayer starter with the player's task in it, or null when they have none (or it can't be read). */
	static String slayerText(GameData.SlayerTask task)
	{
		if (task == null || task.remaining <= 0 || task.name == null)
		{
			return null;
		}
		return "Help me plan my Slayer task: " + task.name + ", " + task.remaining + " left"
			+ (task.area == null ? "" : ", in " + task.area);
	}

	/** The quest starter with the quests the player has started, or null for none, or too many to name. */
	static String questText(List<String> started)
	{
		if (started.isEmpty() || started.size() > MAX_QUESTS)
		{
			return null;
		}
		return started.size() == 1 ? "Help me with the quest " + started.get(0)
			: "Help me with one of my quests: " + String.join(", ", started.subList(0, started.size() - 1)) + " or "
				+ started.get(started.size() - 1);
	}

	/** {@code start}: puts a starter's text in the input box. */
	EmptyChat(Consumer<Starter> start)
	{
		super(new StackLayout(6));
		setOpaque(false);
		setBorder(new EmptyBorder(0, 8, 0, 8));
		MessageView title = new MessageView();
		title.setTextFont(PanelStyle.HEADING_FONT);
		title.setAlignment(StyleConstants.ALIGN_CENTER);
		title.setPlainText("What can I help with?");
		title.setBorder(new EmptyBorder(0, 0, 6, 0));
		add(title);
		for (Starter s : STARTERS)
		{
			FlatButton chip = new FlatButton(s.label, null, null)
				.filled(null, PanelStyle.OUTLINE_COLOR, false);
			chip.setFont(PanelStyle.TEXT_FONT);
			chip.setForeground(PanelStyle.TEXT_COLOR);
			chip.setBorder(new EmptyBorder(7, 10, 7, 10));
			chip.setHorizontalAlignment(SwingConstants.LEFT);
			chip.addActionListener(e -> start.accept(s));
			JPanel row = new JPanel(new BorderLayout());
			row.setOpaque(false);
			row.add(chip, BorderLayout.CENTER);
			chips.add(chip);
			add(row);
		}
		MessageView tip = MessageRow.mutedLine(StyleConstants.ALIGN_CENTER);
		tip.setPlainText("You can also ask from the game's chatbox: type ::ai and your question.");
		tip.setBorder(new EmptyBorder(6, 0, 0, 0));
		tip.setVisible(true);
		add(tip);
	}
}
