# Developing AI Chat

Needs a JDK 11 to 23 (17 or 21 recommended; newer ones are untested).

```bash
./gradlew build   # compile and test (Windows: gradlew.bat build)
./gradlew run     # RuneLite's developer client with the plugin loaded
```

- To log in with a Jagex account in the developer client, follow RuneLite's
  [Using Jagex Accounts](https://github.com/runelite/runelite/wiki/Using-Jagex-Accounts).
- To try it for free, run a model with [Ollama](https://ollama.com) (`ollama pull llama3.2`). Set **Provider** to
  **OpenAI-compatible**, **Base URL** to `http://localhost:11434/v1` and **Model** to `llama3.2`.
- The repo follows RuneLite's [example-plugin](https://github.com/runelite/example-plugin), but its Gradle wrapper is
  ahead (8.14.5) for two security fixes: GHSA-mqwm-5m85-gmcv and GHSA-w78c-w6vf-rw82.

`./gradlew run` logs one debug line per finished request, with the model and its tokens but never what was said:

```
reply from claude-opus-5-5: 1204 input, 3410 from cache, 0 written to cache, 352 output tokens
```

Use it to check that Claude's prompt caching works: one message writes the chat to the cache, and the next, within a few
minutes, reads it back. Very short chats aren't cached.

## Code

Everything is in `src/main/java/com/aichat`. A message goes from `AiChatPanel` or the chatbox to `AiChatPlugin`, then
`RequestRunner`, then a provider (`ChatApi`), which calls tools through `ToolBox` as it answers.

| Area | Classes |
|---|---|
| Plugin | `AiChatPlugin` (lifecycle, threads, wiring), `AiChatConfig`, `AskMenu` (right-click **Ask AI**), `GameChatEcho` (replies as game chat) |
| Requests | `RequestRunner` (send, stream, Stop, Retry, titles), `ConversationBuilder` (what's sent, summaries, titles), `Throttle` (paces redraws) |
| Providers | `ChatApi` (shared types and helpers), `AnthropicApi`, `OpenAiApi`, `ReplyRun` (their shared retries, rounds and endings), `Sse`, `ProviderSetup` (settings to provider), `ConnectionTester` and `ConnectionCheck` (model list, Test connection) |
| Tools | `ToolBox` (which tools a request gets), `ToolSupport` (what they share), `LookupTools` and `WikiClient` (Wiki, GE prices), `XpCalculator`, `GameDataTools` and `GameData` (the player's own data), `CharacterInfo` (the character note) |
| Chats | `Chat`, `ChatSaver` (when to load and save), `ChatStore` (what's saved), `ChatFile` (the file) |
| Panel | `AiChatPanel` (talks to the plugin through its `Host`), `MessageRow`, `Composer`, `ModelPicker`, `EmptyChat`, `Banner`, `PanelText` (its words) |
| Drawing | `Markdown`, `MessageView`, `TableView`, `StackLayout`, `ShowMore`, `Glyph`, `FlatButton`, `RoundBox`, `PanelStyle` |

To add a tool, give it a spec and a runner in the matching class above, and add it to `ToolBox` if it needs a new one.
Keep the tools' order and wording stable: they're part of the prompt that providers cache.

## Tests

Most classes have a test of the same name. None calls a real provider or the Wiki: `StandIn` is a local server that
gives canned answers and records requests. `SettingName` reads setting names from `AiChatConfig`, so tests and prompts
can't drift from what players see.

CI runs on Ubuntu, macOS and Windows, whose fonts, line ends and displays differ. In panel tests:

- work out sizes from the font, never in fixed pixels;
- read what a text pane shows from its document, since `getText()` uses the system's line ends;
- let the panel's queued events run in their own order rather than laying it out yourself.

## Plugin Hub

The Hub's reviewers read every changed line, so keep changes small. Rules this code keeps to:

- Java 11, with no processes, reflection or `Thread.sleep`.
- No new HTTP or JSON clients: use the injected `OkHttpClient` and `Gson`.
- Open links only through `LinkBrowser.browse`.
- Use files only in the plugin's own folder (`getPluginDirectory()`), off the Swing and client threads.
- Read game data only on the client thread, and never block that or the EDT.
- Send nothing while **Enable AI requests** is off.
- Never render provider, model or Wiki text as HTML.

### Releasing

1. Bump `version` in `runelite-plugin.properties` and merge to `main`.
2. Open a pull request on runelite/plugin-hub that changes only `commit=` in
   [`plugins/osrs-ai-chat`](https://github.com/runelite/plugin-hub/blob/master/plugins/osrs-ai-chat) to the new commit.

That file also carries the Hub's own warning. It already covers everything the plugin can share, so leave it as it is:

```
warning=This plugin submits your IP address, and may submit various account data, to a 3rd-party server not controlled or verified by Runelite developers.
```
