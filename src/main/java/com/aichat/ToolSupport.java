package com.aichat;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;

/** What the tools share: describing them to the model, reading what it asks for, and ending a call. */
@Slf4j
final class ToolSupport
{
	private static final long NOT_A_NUMBER = Long.MIN_VALUE;

	private ToolSupport()
	{
	}

	static JsonObject property(String type, String description)
	{
		JsonObject p = new JsonObject();
		p.addProperty("type", type);
		p.addProperty("description", description);
		return p;
	}

	static JsonObject schema(JsonObject properties, String... required)
	{
		JsonObject s = new JsonObject();
		s.addProperty("type", "object");
		s.add("properties", properties);
		if (required.length > 0)
		{
			JsonArray r = new JsonArray();
			for (String name : required)
			{
				r.add(name);
			}
			s.add("required", r);
		}
		return s;
	}

	/** A text value the model gave, on one line and capped; null when it's missing or blank. */
	static String text(JsonObject input, String key, int max)
	{
		JsonElement e = input == null ? null : input.get(key);
		if (e == null || !e.isJsonPrimitive())
		{
			return null;
		}
		String s = e.getAsString().replaceAll("[\\s\\p{Cc}]+", " ").trim();
		if (s.isEmpty())
		{
			return null;
		}
		return s.length() <= max ? s : s.substring(0, max).trim();
	}

	/**
	 * A whole number the model gave (2, 2.0 or "2"), {@code absent} when it gave none (or a blank), and
	 * {@link #NOT_A_NUMBER} when it isn't one.
	 */
	static long whole(JsonObject input, String key, long absent)
	{
		JsonElement e = input == null ? null : input.get(key);
		if (e == null || e.isJsonNull() || (e.isJsonPrimitive() && e.getAsString().trim().isEmpty()))
		{
			return absent;
		}
		if (!e.isJsonPrimitive())
		{
			return NOT_A_NUMBER;
		}
		try
		{
			return e.getAsBigDecimal().longValueExact();
		}
		catch (NumberFormatException | ArithmeticException ex)
		{
			return NOT_A_NUMBER;
		}
	}

	static String gp(long amount)
	{
		return number(amount) + " gp";
	}

	static String number(long n)
	{
		return String.format(Locale.ROOT, "%,d", n);
	}

	/** Runs {@code r} off the client thread, before the reply carries on. */
	static void handBack(Executor executor, Runnable r)
	{
		try
		{
			executor.execute(r);
		}
		catch (RuntimeException e)
		{
			// RuneLite is closing; the reply won't get far, but it still hears back.
			r.run();
		}
	}

	/** A call's ending: its line for the panel and its result for the model. */
	static final class Outcome
	{
		final String line;
		final ChatApi.ToolResult result;

		Outcome(String line, ChatApi.ToolResult result)
		{
			this.line = line;
			this.result = result;
		}
	}

	/** Ends one call: its line goes to {@code activity}, then its result to {@code done}, together and only once. */
	static final class Report
	{
		private final AtomicBoolean sent = new AtomicBoolean();
		private final Consumer<String> activity;
		private final Consumer<ChatApi.ToolResult> done;

		Report(Consumer<String> activity, Consumer<ChatApi.ToolResult> done)
		{
			this.activity = activity;
			this.done = done;
		}

		/**
		 * For an outcome written up later, on another thread: a bug while writing it still ends the call, with
		 * {@code failed}, instead of leaving the reply waiting for it.
		 */
		void write(Outcome failed, Supplier<Outcome> outcome)
		{
			Outcome o;
			try
			{
				o = outcome.get();
			}
			catch (RuntimeException e)
			{
				log.warn("tool result not written", e);
				o = failed;
			}
			send(o);
		}

		void send(Outcome o)
		{
			send(o.line, o.result);
		}

		/** {@code line} is null for a look-up that wasn't made because its reply had stopped: there's nothing to list. */
		void send(String line, ChatApi.ToolResult result)
		{
			if (!sent.compareAndSet(false, true))
			{
				return;
			}
			try
			{
				if (line != null)
				{
					activity.accept(line);
				}
			}
			catch (RuntimeException e)
			{
				log.warn("tool activity not shown", e);
			}
			done.accept(result);
		}
	}
}
