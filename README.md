<img src="assets/logo.svg" width="96" alt="AI Chat logo: a rune stone with a speech bubble carved in">

# AI Chat

Chat with Claude, ChatGPT or any OpenAI-compatible model without leaving Old School RuneScape. Ask from a side panel or
the chatbox, keep playing, and get a notification when the answer is in. Uses your own API key. Free and open source.

![AI Chat in RuneLite, in the Lumbridge Castle courtyard: Claude answers a question about Slayer in the side panel, with a table of Slayer masters and links to the Wiki, and the reply also starts in the game chatbox](assets/screenshot.png)

## Features

- **Ask from anywhere:** the side panel, `::ai <message>` in the chatbox, a hotkey, or right-click an item, NPC, object
  or quest and choose **Ask AI**. `::ai` messages aren't sent to the game, as long as there's a
  space after `::ai`.
- **Answers from the Wiki:** the assistant can search and read the OSRS Wiki, check Grand Exchange prices and work out
  XP while it answers, and links the pages it used.
- **Answers for your account** (optional, off by default): share your levels, quests, Slayer task and diaries, or your
  gear, inventory, bank and Grand Exchange offers.
- **You see what was shared:** a line above each reply says what it looked up and what of yours it used, and a line
  under your message says when your character details went with it. Click the first for the full list,
  or the second for the details that were sent.
- **Your choice of AI:** Claude, ChatGPT, or any OpenAI-compatible service, such as OpenRouter, Groq, or a free model on
  your own computer with Ollama or LM Studio. Switch models next to Send.
- **Several chats,** saved on your computer, and named by the AI if you like. Long ones are [summarised](#long-chats) instead of cut short.

<p>
<img src="assets/panel-chat.png" width="242" alt="The AI Chat panel: a question about what to bring to Vorkath, and Claude's reply with a table of supplies and a link to the Wiki's Vorkath strategy page">
&nbsp;
<img src="assets/panel-new-chat.png" width="242" alt="A new chat: What can I help with?, four ideas to start from, and the model menu open next to Send">
</p>

## Setup

1. In RuneLite, open the Plugin Hub and install **AI Chat**
   ([its page](https://runelite.net/plugin-hub/show/osrs-ai-chat)).
2. Get an API key from [Claude](https://console.anthropic.com), [ChatGPT](https://platform.openai.com) or your
   OpenAI-compatible service. Models on your own computer ([Ollama](https://ollama.com),
   [LM Studio](https://lmstudio.ai)) don't need one. Providers bill API use per message, and a Claude or ChatGPT
   subscription doesn't include it.
3. In RuneLite's settings, open **AI Chat**, turn on **Enable AI requests** and choose a **Provider**. Then paste your
   **API key** in that provider's section. An OpenAI-compatible service also needs its **Base URL**, for example
   `http://localhost:11434/v1` for Ollama.
4. Open the panel (the rune icon in the sidebar), pick a model next to Send, and ask away.

If something's wrong, choose **Test connection** from the **⋯** menu. Some services, such as OpenRouter, list their
models for any key, so there it only checks the URL.

## Tips

- **Enter** sends, **Esc** stops a reply, and **Up** in an empty box brings back your last question.
- **Retry** asks again after an error or a stop, or gets a new answer to your latest question.
- Look-ups need a model that can use tools. One that can't answers from memory, and says so.
- The assistant can only see your character and items while you're logged in, and your bank once you've opened it.

## Privacy

Nothing is sent until you turn on **Enable AI requests**, and turning it off stops anything on its way. Everything goes
straight from RuneLite to the services below, with no server in between. Like any internet request, that includes your
IP address. Their own privacy policies apply.

**To your AI provider**

| What | When |
|---|---|
| Your message, that chat so far (or its summary), short instructions about the plugin, and your **Custom instructions** | Every message. If you switch provider mid-chat, the new one gets the chat so far |
| What the assistant looked up: Wiki pages, GE prices, and anything below that you share | With the reply it's for. Claude usually gets a chat's earlier look-ups again with each new message too, until RuneLite closes |
| Character name, account type, combat, total and skill levels, quest points, and quests completed or started | Only with **Share character details** on: with your first message in a chat, and again when something changed |
| Slayer task, points and streak, and completed achievement diaries | Only with **Share character details** on, when a question needs them |
| Worn equipment, inventory, bank and Grand Exchange offers, with prices | Only with **Share items and gear** on, when a question needs them |
| A chat's first message, on its own, to make a title for the chat | Only with **Name chats with AI** on: once for each new chat, with that message |
| Your API key, to list the models it can use | When AI Chat starts, when you turn on AI requests or change the provider, key or URL, and on **Test connection** or **Refresh list** |

**To the OSRS Wiki,** while **Wiki look-ups** is on (the default): search words and page titles. AI Chat adds nothing
about your account, but the assistant writes the search words from your question and anything you've shared, such as an
item from your bank. GE prices come from the list RuneLite already has, so checking one sends nothing.

**Never sent:** your login details, where you are in the game, what's around you, or anything about other players.
**Ask AI** only puts the name of what you clicked in the input box, and isn't offered on players; it goes nowhere unless
you press Send.

**Kept on your computer**

- **Your API key** is only sent to the provider it belongs to, and never over plain `http://` to another computer on the
  internet. RuneLite stores it unencrypted with your other settings, and on RuneLite's servers if you use profile sync.
- **Chats** are saved in `.runelite/plugin-data/osrs-ai-chat/chats.json`, with any character details sent and a list of
  what was looked up, but not what the look-ups said. Clearing or deleting a chat removes it from the file. Turning off
  **Save chat history** deletes the file. Uninstalling doesn't, so turn that off first or delete the folder.
  Text you haven't sent is never saved. With several RuneLite windows open, only the first saves its chats.
- **Your bank** can only be read while it's open, so AI Chat remembers your last look at it, in memory, while **Share
  items and gear** is on.
- **Notifications** say which assistant replied, not what you asked.

## Long chats

Once a chat would send more than 40 messages, AI Chat asks the same model for a short summary of the oldest ones, then
sends that with the newest 16 or so. This takes one extra request. A note before your question says so: click it to read
the summary. The messages it covers are drawn fainter.

- Press **Skip** while the summary is being made to send the whole chat instead.
- If the provider says a chat is too long for the model, AI Chat summarises everything before your question and asks
  once more. If that's still too long, start a new chat or choose a model that can take more.
- Ollama doesn't say so: past the model's context size it quietly forgets the start of the chat. Raise that in Ollama.
- The latest 200 messages of each chat are saved, plus any older ones still being sent.

## Settings

| Section | Setting | Default | |
|---|---|---|---|
| General | Enable AI requests | off | Nothing is sent until this is on |
| | Provider | Claude | Only this provider's section below is used |
| | Custom instructions | | Added to every chat, for example "I'm an ironman" |
| | Wiki look-ups | on | Lets the assistant search and read the OSRS Wiki |
| | Name chats with AI | off | Names each new chat with a short title from the model, for one extra request. With this off, or if no title comes back, a chat is named after its first message |
| Claude | API key / Model | / `claude-opus-5-5` | Any Claude model |
| ChatGPT | API key / Model | / `gpt-6-luna` | Any OpenAI chat model |
| Other (OpenAI-compatible) | Base URL / API key / Model | | The URL usually ends in `/v1` |
| | Thinking | Short (faster) | *Model default* leaves it to the service; choose it if a model that doesn't normally think starts to |
| Data & privacy | Share character details | off | See [Privacy](#privacy) |
| | Share items and gear | off | See [Privacy](#privacy) |
| | Save chat history | on | Keeps chats when RuneLite closes, on this computer |
| Notifications & game chat | Notify on reply | on | Turn on *send when focused* to get it while playing |
| | Show replies in game chat | on | Echoes replies into the chatbox |
| | Game chat reply length | 500 | Longer replies are cut in the chatbox, never in the panel |
| | Ask hotkey | none | Opens an "Ask:" box in the chatbox, as `::ai` alone does |
| | Ask AI in right-click menus | on | Adds **Ask AI** to items, NPCs, objects and quests |

To keep costs down, Claude requests use Anthropic's prompt caching, which reads the earlier part of a chat at a fraction
of the price. If Anthropic's safety filter declines a request, Anthropic retries it on another Claude model where the
chosen one offers that. ChatGPT and OpenAI-compatible models are asked to keep their thinking short, so they answer
faster.

---

Independent project, not affiliated with or endorsed by Anthropic, OpenAI, Jagex or RuneLite. The assistant can't control
the game. [Developing AI Chat](DEVELOPMENT.md) · [Security](SECURITY.md) · [BSD-2-Clause](LICENSE)
