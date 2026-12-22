package com.aichat;

import com.google.gson.Gson;
import com.google.inject.Provides;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.inject.Inject;
import javax.swing.SwingUtilities;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.ItemContainerChanged;
import net.runelite.api.events.MenuOpened;
import net.runelite.api.events.ScriptCallbackEvent;
import net.runelite.api.gameval.VarClientID;
import net.runelite.client.Notifier;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.chat.ChatMessageManager;
import net.runelite.client.chat.QueuedMessage;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.config.RuneLiteConfig;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ClientShutdown;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.chatbox.ChatboxPanelManager;
import net.runelite.client.input.KeyManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.util.HotkeyListener;
import net.runelite.client.util.ImageUtil;
import okhttp3.OkHttpClient;

/**
 * Chat with Claude, ChatGPT or any OpenAI-compatible model from inside RuneLite, with the player's own API key. Sends
 * what the player types; with their settings, the assistant also looks things up on the OSRS Wiki and, only if they
 * turn that on, sees their character, items and gear. This class runs the plugin: its lifecycle, threads and wiring.
 * {@link RequestRunner} sends the messages, {@link AiChatPanel} shows them.
 */
@Slf4j
@PluginDescriptor(
	name = "AI Chat",
	internalName = "osrs-ai-chat",
	description = "Chat with Claude, ChatGPT or any OpenAI-compatible model from a side panel or ::ai, with your own API key; it can look things up on the OSRS Wiki, and you get notified in game when it replies",
	tags = {"claude", "chatgpt", "openai", "anthropic", "ollama", "ai", "llm", "assistant", "chat", "wiki", "notifications"}
)
public class AiChatPlugin extends Plugin
{
	/** Typed in the chatbox: "::ai what should I train next?". */
	private static final String PREFIX = "::ai";
	private static final String CLOSED = "Stopped: RuneLite was closed.";

	/**
	 * What the assistant is told before every chat. The same words all session, whatever the settings (the tools say
	 * what's available): providers cache the start of a request, and only an unchanged start is read from the cache.
	 */
	static final String SYSTEM_PROMPT = "You are the assistant in AI Chat, a RuneLite plugin: an Old School RuneScape "
		+ "player is chatting with you from inside the game client, often while playing. Keep answers short and direct "
		+ "by default, but when the player asks for something long, like a full list or a step-by-step guide, give all "
		+ "of it: the side panel scrolls, and the game chat only shows the beginning. The panel is narrow and shows "
		+ "Markdown: short paragraphs, lists, **bold**, links and small tables are fine (keep tables to two or three "
		+ "columns of short cells; wider ones are shown as cards), and a short heading can break up a long guide. "
		+ "Questions about the game are about Old School RuneScape, not RuneScape 3. Game details such as drop rates, "
		+ "requirements and prices change, so check them with your tools when you have them (wiki_search and wiki_page "
		+ "read the OSRS Wiki, ge_price gives Grand Exchange prices from RuneLite) rather than relying on memory, and use "
		+ "xp_calculator for sums with XP and levels. When you used a Wiki page, link it, as https://oldschool.runescape.wiki/w/Page_name. Without the tools, say when "
		+ "you're unsure and suggest the OSRS Wiki. Tools that read the player's equipment, inventory, bank, Grand Exchange "
		+ "offers, Slayer task or achievement diaries are only offered when the player has chosen to share those; if you have "
		+ "other tools but not the one you'd need, say which setting would allow it (\"Share items and gear\" or \"Share "
		+ "character details\"). You can't see or control the game otherwise. If the player has chosen to share their character, "
		+ "their message starts with a [Character: ...] note with details from the game.";

	@Inject
	private Client client;

	@Inject
	private ClientThread clientThread;

	@Inject
	private ClientToolbar clientToolbar;

	@Inject
	private ChatMessageManager chatMessageManager;

	@Inject
	private ChatboxPanelManager chatboxPanelManager;

	@Inject
	private KeyManager keyManager;

	@Inject
	private Notifier notifier;

	@Inject
	private AiChatConfig config;

	/** The chosen provider, as the settings describe it. */
	private ProviderSetup provider;

	/** For the model picker: sets the chosen provider's model, as the settings panel would. */
	@Inject
	private ConfigManager configManager;

	/** For RuneLite's "Use actively traded price" setting, which GE prices follow. */
	@Inject
	private RuneLiteConfig runeLiteConfig;

	@Inject
	private ItemManager itemManager;

	@Inject
	private Gson gson;

	@Inject
	private OkHttpClient okHttpClient;

	/**
	 * For reading and writing the saved chats, off the Swing and client threads; for the AI providers' waits before a
	 * retry; and for the short waits between redraws of a reply as it streams in. Shared with RuneLite: short tasks only.
	 */
	@Inject
	private ScheduledExecutorService executor;

	/** For AI requests: they can take a while, and replies shouldn't land in RuneLite's disk cache. */
	private OkHttpClient apiHttp;
	/** For "Test connection" and the model picker's list: a list that takes longer than a few seconds isn't coming. */
	private OkHttpClient testHttp;
	/**
	 * Optional request settings each service and model has refused, while the plugin runs: OpenAI-compatible settings,
	 * and Claude models that don't take server-side fallback.
	 */
	private final Map<String, Set<String>> refusedOptions = new ConcurrentHashMap<>();
	/** The player's own account, for the game-data tools, with the bank as last seen while AI Chat is on. */
	private GameData gameData;
	/**
	 * What every request's tools are made from: the OSRS Wiki (which sends nothing while AI requests or Wiki look-ups
	 * are off), RuneLite's own GE prices, and the player's account.
	 */
	private ToolBox.Parts tools;
	private RequestRunner runner;
	/**
	 * EDT: "Save chat history", saving to the plugin's folder (its file work runs on {@link #executor}). Kept while
	 * RuneLite runs, like the chats: the file is opened once.
	 */
	private ChatSaver saver;
	/** EDT: the provider's list of models, for "Test connection" and the model picker. */
	private ConnectionTester tester;
	private AiChatPanel panel;
	private NavigationButton navButton;

	// Swing EDT state.
	private final List<Chat> chats = new ArrayList<>();
	private Chat current;
	private int chatCounter;
	/** Client thread: replies that arrived while logged out, echoed once the player logs in. */
	private final List<String[]> heldEchoes = new ArrayList<>();

	private final HotkeyListener askHotkey = new HotkeyListener(() -> config.askHotkey())
	{
		@Override
		public void hotkeyPressed()
		{
			clientThread.invoke(AiChatPlugin.this::openAskPrompt);
		}
	};

	@Provides
	AiChatConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(AiChatConfig.class);
	}

	@Override
	protected void startUp()
	{
		// startUp runs on the EDT.
		apiHttp = okHttpClient.newBuilder()
			.cache(null)
			// A redirect would carry the API key to wherever it points.
			.followRedirects(false)
			.followSslRedirects(false)
			// Replies stream in as they're written, but a model on the player's own computer can take minutes to start,
			// and a service that ignores streaming sends nothing until the whole reply is done.
			.readTimeout(10, TimeUnit.MINUTES)
			// A long reply from a slow local model streams in for a long time; Stop is there for the player.
			.callTimeout(30, TimeUnit.MINUTES)
			.build();
		testHttp = apiHttp.newBuilder()
			.readTimeout(15, TimeUnit.SECONDS)
			.callTimeout(20, TimeUnit.SECONDS)
			.build();
		refusedOptions.clear();
		provider = new ProviderSetup(config);
		if (gameData == null)
		{
			gameData = new GameData(client, itemManager);
		}
		forgetBankUnlessShared();
		Requests requests = new Requests();
		tools = new ToolBox.Parts(new WikiClient(okHttpClient, gson, () -> config.aiRequests() && config.wikiLookups()),
			new LookupTools.RuneLitePrices(itemManager, clientThread, executor, runeLiteConfig::useWikiItemPrices),
			gameData, clientThread::invoke, executor, this::canShareItems, requests::shareCharacter);
		runner = new RequestRunner(requests, SwingUtilities::invokeLater, executor);
		tester = new ConnectionTester(SwingUtilities::invokeLater, () ->
		{
			if (panel != null)
			{
				panel.refreshAll();
			}
		});
		if (saver == null)
		{
			saver = new ChatSaver(new ChatFile(this::getPluginDirectory, gson), gson, SwingUtilities::invokeLater, executor,
				new Saving());
		}
		// Chats outlive turning the plugin off and on: they're kept for as long as RuneLite runs, and, with "Remember
		// chats", on disk for the next time.
		if (chats.isEmpty())
		{
			current = addChat();
		}
		else if (current == null || !chats.contains(current))
		{
			current = chats.get(chats.size() - 1);
		}
		panel = new AiChatPanel(new Panel());
		listModels();
		BufferedImage icon = ImageUtil.loadImageResource(AiChatPlugin.class, "icon.png");
		navButton = NavigationButton.builder()
			.tooltip("AI Chat")
			.icon(icon)
			.priority(8)
			.panel(panel)
			.build();
		clientToolbar.addNavigation(navButton);
		keyManager.registerKeyListener(askHotkey);
		// "Save chat history" may have changed while AI Chat was off, unseen by onConfigChanged: act on it now.
		saver.apply();
	}

	@Override
	protected void shutDown()
	{
		keyManager.unregisterKeyListener(askHotkey);
		// The chats are kept for when the plugin is turned back on, but nothing is left waiting for a reply.
		stopAll("Stopped: AI Chat was turned off.");
		tester.stop();
		saver.saveNow();
		// Not kept while AI Chat is off: a setting turned off meanwhile isn't heard about.
		clientThread.invokeLater(gameData::forgetBank);
		panel.refreshAll();
		clientToolbar.removeNavigation(navButton);
		navButton = null;
		panel = null;
		clientThread.invokeLater(heldEchoes::clear);
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged e)
	{
		if (AiChatConfig.GROUP.equals(e.getGroup()))
		{
			Runnable apply = () ->
			{
				if (panel == null)
				{
					return;
				}
				// "Nothing is sent while this is off": that includes requests already on their way.
				if ("aiRequests".equals(e.getKey()) && !config.aiRequests())
				{
					stopAll("Stopped: AI requests were turned off.");
					tester.stop();
				}
				if ("rememberChats".equals(e.getKey()))
				{
					saver.apply();
				}
				// Another provider, key or address: the picker's list is asked for again (never with AI requests off).
				listModels();
				panel.refreshAll();
			};
			// Settings are usually changed on the Swing thread: act at once there, so that no tool round or retry
			// that's already due can go out after "Enable AI requests" was turned off.
			if (SwingUtilities.isEventDispatchThread())
			{
				apply.run();
			}
			else
			{
				SwingUtilities.invokeLater(apply);
			}
			if ("shareItems".equals(e.getKey()) || "aiRequests".equals(e.getKey()))
			{
				forgetBankUnlessShared();
			}
		}
	}

	/**
	 * Client thread. The bank can only be read while it's open, so it's kept as last seen, for get_bank: only while it
	 * could be shared.
	 */
	@Subscribe
	public void onItemContainerChanged(ItemContainerChanged e)
	{
		if (canShareItems())
		{
			gameData.itemContainerChanged(e);
		}
	}

	private boolean canShareItems()
	{
		return config.aiRequests() && config.shareItems();
	}

	private boolean canShareCharacter()
	{
		return config.aiRequests() && config.sendCharacter();
	}

	/** The bank as last seen isn't kept where it can't be shared. Also checked when AI Chat is turned on. */
	private void forgetBankUnlessShared()
	{
		if (!canShareItems())
		{
			clientThread.invokeLater(gameData::forgetBank);
		}
	}

	// ------------------------------------------------------------------
	// Provider setup
	// ------------------------------------------------------------------

	/** What's missing before messages can be sent, or null when the chosen provider is set up. */
	String setupProblem()
	{
		return provider.problem();
	}

	/** What's missing before "Test" can ask the provider, or null: it needs no model, since it's how one is found. */
	String testProblem()
	{
		return provider.connectionProblem();
	}

	/** Null if not set up; see {@link #setupProblem()}. */
	private ChatApi api()
	{
		return provider.api(apiHttp, gson, executor, refusedOptions);
	}

	/** What a message sent now goes with: the provider and the settings of this moment. Null if not set up. */
	private RequestRunner.Setup setup()
	{
		ChatApi api = api();
		return api == null ? null : new RequestRunner.Setup(api, provider.model(), systemPrompt(), config.sendCharacter(),
			config.shareItems(), config.wikiLookups());
	}

	private String systemPrompt()
	{
		String extra = config.instructions().trim();
		return extra.isEmpty() ? SYSTEM_PROMPT : SYSTEM_PROMPT + "\n\nThe player's own instructions: " + extra;
	}

	// ------------------------------------------------------------------
	// Test connection and the model picker (EDT)
	// ------------------------------------------------------------------

	/**
	 * "Test connection" in the panel's menu: asks the provider which models the key can use, and the banner says what
	 * that means. Sends nothing while AI requests are off.
	 */
	void testConnection()
	{
		ChatApi api = provider.testApi(testHttp, gson, executor, refusedOptions);
		if (api == null)
		{
			return;
		}
		tester.start(api, provider.connection(), sortModels());
		panel.refreshAll();
	}

	/**
	 * The model picker's list: asked for quietly, once for each provider, key and address, when AI Chat starts, when AI
	 * requests are turned on, and when those change. Never while AI requests are off, or before the provider can be
	 * reached.
	 */
	private void listModels()
	{
		tester.list(testProblem(), provider.connection(), () -> provider.testApi(testHttp, gson, executor, refusedOptions),
			sortModels());
	}

	/**
	 * "Refresh list" in the model picker's menu: the list is asked for again, quietly, as the player asked. Never while
	 * AI requests are off, or before the provider can be reached.
	 */
	void refreshModels()
	{
		if (tester.refresh(testProblem(), provider.connection(),
			() -> provider.testApi(testHttp, gson, executor, refusedOptions), sortModels()))
		{
			panel.refreshAll();
		}
	}

	/** Anthropic lists the newest models first, which is worth keeping; the others list theirs in no useful order. */
	private boolean sortModels()
	{
		return config.provider() != AiChatConfig.Provider.CLAUDE;
	}

	/** What the latest "Test" says about the setup as it is now, for the banner, or null when there's nothing to say. */
	ConnectionCheck.Note connectionNote()
	{
		if (testProblem() != null)
		{
			return null;
		}
		return tester.note(provider.connection(), provider.service(), provider.model(), provider.keyed(), provider.keyUnchecked());
	}

	/** The model picker: the provider's model setting becomes {@code model}, as if typed in the settings. */
	void chooseModel(String model)
	{
		if (model != null && !model.trim().isEmpty())
		{
			// Tells onConfigChanged, which shows the new model.
			configManager.setConfiguration(AiChatConfig.GROUP, provider.modelKey(), model.trim());
		}
	}

	// ------------------------------------------------------------------
	// Chatbox input (client thread)
	// ------------------------------------------------------------------

	@Subscribe
	public void onScriptCallbackEvent(ScriptCallbackEvent e)
	{
		if (!"chatDefaultReturn".equals(e.getEventName()))
		{
			return;
		}
		String text = stripPrefix(client.getVarcStrValue(VarClientID.CHATINPUT));
		if (text == null)
		{
			return;
		}

		// Blocked here like the core Twitch plugin's "/t", not via CommandExecuted: an unblocked "::" line is also
		// sent to the game server by the chat script (docheat), and the player's message shouldn't go there.
		int[] intStack = client.getIntStack();
		intStack[client.getIntStackSize() - 3] = 1;

		if (text.isEmpty())
		{
			clientThread.invokeLater(this::openAskPrompt);
		}
		else
		{
			sendFromGame(text);
		}
	}

	/** The message after "::ai", or null if the input isn't for us. */
	static String stripPrefix(String typed)
	{
		if (typed == null)
		{
			return null;
		}
		String t = typed.trim();
		String lower = t.toLowerCase(Locale.ROOT);
		if (lower.equals(PREFIX) || lower.startsWith(PREFIX + " "))
		{
			return t.substring(PREFIX.length()).trim();
		}
		return null;
	}

	/** Client thread. "Ask AI" on what was right-clicked: not while AI requests are off, when there's no one to ask. */
	@Subscribe
	public void onMenuOpened(MenuOpened e)
	{
		if (config.aiRequests() && config.askMenu())
		{
			AskMenu.addTo(client.getMenu(), this::askAbout);
		}
	}

	/** Any thread. Opens the panel with a question about {@code name} in the input box: the player sends it. */
	private void askAbout(String name)
	{
		SwingUtilities.invokeLater(() ->
		{
			if (panel != null)
			{
				clientToolbar.openPanel(navButton);
				panel.askAbout(name);
			}
		});
	}

	private void openAskPrompt()
	{
		if (client.getGameState() != GameState.LOGGED_IN)
		{
			return;
		}
		chatboxPanelManager.openTextInput("Ask:")
			.onDone((Consumer<String>) text ->
			{
				// onDone runs on the AWT thread.
				if (text != null && !text.trim().isEmpty())
				{
					sendFromGame(text.trim());
				}
			})
			.build();
	}

	/** Any thread. */
	private void sendFromGame(String text)
	{
		SwingUtilities.invokeLater(() ->
		{
			if (panel == null)
			{
				// AI Chat was turned off in the meantime.
				return;
			}
			String problem = setupProblem();
			if (problem != null)
			{
				keepDraft(text);
				gameMessage("AI Chat: " + problem + " Your message is waiting in the AI Chat panel.");
				return;
			}
			Chat chat = current;
			if (chat == null || chat.isRunning())
			{
				keepDraft(text);
				gameMessage("AI Chat: still waiting for the last reply. Your message is waiting in the AI Chat panel.");
				return;
			}
			RequestRunner.Setup setup = setup();
			runner.send(chat, text, setup);
			sent();
			gameMessage("Asked " + setup.api.displayName() + (chat.namedByPlayer ? " (" + chat.name + ")" : "")
				+ ". You'll be pinged when there's a reply.");
		});
	}

	// ------------------------------------------------------------------
	// Chats (EDT)
	// ------------------------------------------------------------------

	/** Returns false if the message can't be sent right now; the panel keeps the text. */
	boolean send(String text)
	{
		Chat chat = current;
		if (chat == null)
		{
			return false;
		}
		RequestRunner.Setup setup = setup();
		if (setup == null)
		{
			notSetUp();
			return false;
		}
		if (chat.isRunning())
		{
			showError("Still waiting for the last reply. Send this when it's in, or press Stop.");
			return false;
		}
		runner.send(chat, text, setup);
		sent();
		return true;
	}

	/**
	 * "Retry" on {@code m}, the chat's last message: the question that went unanswered goes again, or, on the latest
	 * reply, its question is asked again for a new one. With the settings of now.
	 */
	void retry(Chat chat, Chat.Message m)
	{
		if (!chats.contains(chat) || chat.isRunning() || chat.messages.isEmpty()
			|| chat.messages.get(chat.messages.size() - 1) != m)
		{
			return;
		}
		RequestRunner.Setup setup = setup();
		if (setup == null)
		{
			notSetUp();
			return;
		}
		if (runner.retry(chat, setup) || runner.regenerate(chat, m, setup))
		{
			showError(null);
			sent();
		}
	}

	/** A message went: a Test's good news has been read by now, and makes way for the conversation. */
	private void sent()
	{
		if (tester.sent(provider.connection(), provider.service(), provider.model(), provider.keyed(), provider.keyUnchecked()))
		{
			panel.refreshAll();
		}
	}

	/** EDT. Put text back in the panel's input box. */
	private void keepDraft(String text)
	{
		if (panel != null)
		{
			panel.restoreDraft(text);
		}
	}

	private Chat addChat()
	{
		Chat c = new Chat("Chat " + (++chatCounter));
		chats.add(c);
		return c;
	}

	void newChat()
	{
		current = addChat();
		panel.refreshAll();
		panel.focusInput();
	}

	void selectChat(Chat chat)
	{
		if (chat != null && chat != current && chats.contains(chat))
		{
			current = chat;
			panel.refreshAll();
		}
	}

	void stop()
	{
		if (current != null)
		{
			runner.stop(current);
		}
	}

	// These take the chat from where the action started: the selection can change while a dialog is open.

	void renameChat(Chat chat, String name)
	{
		chat.name = name;
		chat.defaultName = false;
		chat.namedByPlayer = true;
		saver.saveSoon();
		panel.refreshAll();
	}

	void clearChat(Chat chat)
	{
		RequestRunner.cancel(chat);
		chat.messages.clear();
		chat.summary = null;
		chat.leftOut = 0;
		chat.leftOutSummarized = 0;
		chat.leftOutNote = null;
		saver.saveSoon();
		panel.refreshAll();
	}

	void deleteChat(Chat chat)
	{
		RequestRunner.cancel(chat);
		int index = chats.indexOf(chat);
		chats.remove(chat);
		if (chats.isEmpty())
		{
			addChat();
		}
		if (current == chat)
		{
			current = chats.get(Math.max(0, Math.min(index, chats.size() - 1)));
		}
		saver.saveSoon();
		panel.refreshAll();
	}

	/** A starter with the player's own Slayer task or quests in it, only with "Share character details". */
	private void personalise(EmptyChat.Starter starter, Consumer<String> done)
	{
		if (starter.detail == null || !canShareCharacter())
		{
			return;
		}
		// invokeLater: reading quest states runs a game script, which can't happen inside another one.
		clientThread.invokeLater(() ->
		{
			String text = null;
			try
			{
				if (client.getGameState() == GameState.LOGGED_IN)
				{
					text = starter.detail == EmptyChat.Detail.SLAYER_TASK ? EmptyChat.slayerText(gameData.slayerTask())
						: EmptyChat.questText(CharacterInfo.questsInProgress(client));
				}
			}
			catch (RuntimeException e)
			{
				// The plain starter is in the box already.
				log.debug("couldn't fill in a starter", e);
			}
			if (text != null)
			{
				String filled = text;
				SwingUtilities.invokeLater(() -> done.accept(filled));
			}
		});
	}

	/** What {@link AiChatPanel} needs from the plugin. On the EDT. */
	private final class Panel implements AiChatPanel.Host
	{
		@Override
		public List<Chat> chats()
		{
			return chats;
		}

		@Override
		public Chat currentChat()
		{
			return current;
		}

		@Override
		public String setupProblem()
		{
			return AiChatPlugin.this.setupProblem();
		}

		@Override
		public String testProblem()
		{
			return AiChatPlugin.this.testProblem();
		}

		@Override
		public ConnectionCheck.Note connectionNote()
		{
			return AiChatPlugin.this.connectionNote();
		}

		@Override
		public void dismissNote()
		{
			tester.dismiss();
		}

		/** The model new messages go to, as set for the chosen provider. */
		@Override
		public String model()
		{
			return provider.model();
		}

		@Override
		public List<String> modelChoices()
		{
			ConnectionCheck check = tester.check(provider.connection());
			return ConnectionCheck.choices(provider.model(), check == null ? null : check.models);
		}

		@Override
		public String modelTip()
		{
			return ConnectionCheck.pickerTip(tester.check(provider.connection()), testProblem(), provider.service(),
				provider.model());
		}

		@Override
		public String modelNote()
		{
			return ConnectionCheck.listNote(tester.check(provider.connection()), testProblem(), provider.service());
		}

		@Override
		public void refreshModels()
		{
			AiChatPlugin.this.refreshModels();
		}

		@Override
		public boolean send(String text)
		{
			return AiChatPlugin.this.send(text);
		}

		@Override
		public void stop()
		{
			AiChatPlugin.this.stop();
		}

		@Override
		public void retry(Chat chat, Chat.Message m)
		{
			AiChatPlugin.this.retry(chat, m);
		}

		@Override
		public void newChat()
		{
			AiChatPlugin.this.newChat();
		}

		@Override
		public void selectChat(Chat chat)
		{
			AiChatPlugin.this.selectChat(chat);
		}

		@Override
		public void renameChat(Chat chat, String name)
		{
			AiChatPlugin.this.renameChat(chat, name);
		}

		@Override
		public void clearChat(Chat chat)
		{
			AiChatPlugin.this.clearChat(chat);
		}

		@Override
		public void deleteChat(Chat chat)
		{
			AiChatPlugin.this.deleteChat(chat);
		}

		@Override
		public void testConnection()
		{
			AiChatPlugin.this.testConnection();
		}

		@Override
		public void chooseModel(String model)
		{
			AiChatPlugin.this.chooseModel(model);
		}

		@Override
		public void personalise(EmptyChat.Starter starter, Consumer<String> done)
		{
			AiChatPlugin.this.personalise(starter, done);
		}
	}

	/** What {@link RequestRunner} needs from the plugin. Everything but the tools' callbacks runs on the EDT. */
	private final class Requests implements RequestRunner.Host
	{
		@Override
		public boolean aiRequests()
		{
			return config.aiRequests();
		}

		@Override
		public boolean shareCharacter()
		{
			return canShareCharacter();
		}

		@Override
		public void readCharacter(Consumer<String> done)
		{
			// invokeLater: reading quest states runs a game script, which can't happen inside another one.
			clientThread.invokeLater(() ->
			{
				String context = null;
				try
				{
					context = client.getGameState() == GameState.LOGGED_IN ? CharacterInfo.describe(client) : null;
				}
				catch (RuntimeException e)
				{
					// Send the message without it rather than leave the chat waiting forever.
					log.debug("couldn't read character info", e);
				}
				done.accept(context);
			});
		}

		@Override
		public ToolBox tools(RequestRunner.Setup setup, BooleanSupplier wanted, Consumer<String> activity, Runnable started)
		{
			return tools.forRequest(setup, wanted, activity, started);
		}

		@Override
		public boolean has(Chat chat)
		{
			return chats.contains(chat);
		}

		@Override
		public void changed(Chat chat)
		{
			saver.saveSoon();
			if (panel != null)
			{
				panel.refreshAll();
			}
		}

		@Override
		public void live(Chat chat)
		{
			if (panel != null)
			{
				panel.refreshLive(chat);
			}
		}

		@Override
		public void ended(Chat chat, Chat.Message m)
		{
			ping(chat, m);
		}
	}

	// ------------------------------------------------------------------
	// Saved chats ("Save chat history")
	// ------------------------------------------------------------------

	/** What {@link ChatSaver} needs from the plugin. On the EDT, except {@link #rememberChats}. */
	private final class Saving implements ChatSaver.Host
	{
		@Override
		public boolean rememberChats()
		{
			return config.rememberChats();
		}

		@Override
		public List<Chat> chats()
		{
			return chats;
		}

		@Override
		public Chat current()
		{
			return current;
		}

		@Override
		public void restored(Chat shown)
		{
			current = shown;
			chatCounter = Math.max(chatCounter, chats.size());
			if (panel != null)
			{
				panel.refreshAll();
			}
		}

		@Override
		public void note(String text)
		{
			showError(text);
		}
	}

	/**
	 * RuneLite doesn't turn plugins off when it closes, so this is the last chance to save. A reply on its way stops
	 * as it does when AI Chat is turned off: what was shown of it is kept, and the question can be retried next time.
	 */
	@Subscribe
	public void onClientShutdown(ClientShutdown e)
	{
		// RuneLite posts this from the Swing thread, where the chats live; anywhere else, save without waiting.
		if (!SwingUtilities.isEventDispatchThread())
		{
			SwingUtilities.invokeLater(() ->
			{
				stopAll(CLOSED);
				saver.close();
			});
			return;
		}
		stopAll(CLOSED);
		ScheduledFuture<?> saved = saver.close();
		if (saved != null)
		{
			// RuneLite waits for this (up to a few seconds) before exiting.
			e.waitFor(saved);
		}
	}

	/** EDT. Stops every chat's request, if any, with {@code note} saying why. */
	private void stopAll(String note)
	{
		for (Chat c : chats)
		{
			runner.stop(c, note);
		}
	}

	private void showError(String message)
	{
		if (panel != null)
		{
			panel.showNote(message);
		}
	}

	/** A message can't go because AI Chat isn't set up: the panel points to its banner, which says why. */
	private void notSetUp()
	{
		if (panel != null)
		{
			panel.notSetUp();
		}
	}

	// ------------------------------------------------------------------
	// Game chat
	// ------------------------------------------------------------------

	private void ping(Chat chat, Chat.Message m)
	{
		boolean ok = m.role == Chat.Role.ASSISTANT;
		String who = ok ? m.who : "AI Chat";
		// An automatic chat name is just the start of the player's question: left out of notifications (they can
		// outlive the session) and of the game chat (where it was just asked).
		String name = chat.namedByPlayer ? chat.name : null;
		String text = m.text;
		String where = name != null ? " in \"" + name + "\"" : "";
		clientThread.invokeLater(() ->
		{
			notifier.notify(config.notifyOnDone(), (ok ? who + " replied" : "AI Chat hit a problem") + where);
			if (!config.echoToChat())
			{
				return;
			}
			String label = ok ? who : "AI Chat (error)";
			if (client.getGameState() == GameState.LOGGED_IN)
			{
				echo(label, name, text);
			}
			else if (heldEchoes.size() < 10)
			{
				// Chat added at the login screen is never seen; keep it for later.
				heldEchoes.add(new String[]{label, name, text});
			}
		});
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged e)
	{
		if (e.getGameState() == GameState.LOGGED_IN && !heldEchoes.isEmpty())
		{
			for (String[] held : heldEchoes)
			{
				echo(held[0], held[1], held[2]);
			}
			heldEchoes.clear();
		}
	}

	/** Client thread. {@code chatName}: shown with the first message, or null. */
	private void echo(String label, String chatName, String text)
	{
		for (String message : GameChatEcho.echoMessages(label, chatName, text, config.echoMaxChars()))
		{
			queueChat(message);
		}
	}

	private void gameMessage(String text)
	{
		queueChat(GameChatEcho.highlighted(text));
	}

	/** Thread-safe: the queue is flushed on the client thread. ChatMessageBuilder.append(String) escapes tags. */
	private void queueChat(String formatted)
	{
		chatMessageManager.queue(QueuedMessage.builder()
			.type(ChatMessageType.CONSOLE)
			.runeLiteFormattedMessage(formatted)
			.build());
	}
}
