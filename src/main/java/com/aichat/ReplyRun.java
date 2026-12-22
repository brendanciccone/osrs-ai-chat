package com.aichat;

import com.google.gson.JsonArray;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.extern.slf4j.Slf4j;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * One reply, as both providers go about it: its rounds of tool calls, its retries, and the one answer the listener
 * gets. What's asked and how the answer reads is the provider's part.
 */
@Slf4j
abstract class ReplyRun
{
	final ChatApi.Conversation conversation;
	final ChatApi.Listener listener;
	final ChatApi.Pending pending = new ChatApi.Pending();
	/** This reply's messages so far: the model's, and the tool results sent back. */
	JsonArray produced = new JsonArray();
	/** The text of the rounds before this one. */
	final List<String> texts = new ArrayList<>();
	final ChatApi.Usage usage = new ChatApi.Usage();
	final AtomicBoolean over = new AtomicBoolean();
	String model;
	int toolRounds;
	int retries;
	private final OkHttpClient http;
	/** The plugin's scheduler, for waiting before a retry. */
	private final ScheduledExecutorService scheduler;
	/** Who's asked, for messages: "Anthropic". */
	private final String who;
	private final String couldntSend;

	ReplyRun(OkHttpClient http, ScheduledExecutorService scheduler, ChatApi.Conversation conversation,
		ChatApi.Listener listener, String who, String couldntSend)
	{
		this.http = http;
		this.scheduler = scheduler;
		this.conversation = conversation;
		this.listener = listener;
		this.who = who;
		this.couldntSend = couldntSend;
		model = conversation.model;
	}

	/** Sends this round's request. Throws if OkHttp won't take it (a header value it rejects). */
	abstract void request();

	/** An answer arrived, whatever its status. */
	abstract void answered(Response response, ResponseBody body);

	/** No answer arrived. */
	abstract void failed(IOException e);

	void enqueue(Request request)
	{
		Call call = http.newCall(request);
		pending.set(call);
		call.enqueue(new Callback()
		{
			@Override
			public void onFailure(Call c, IOException e)
			{
				failed(e);
			}

			@Override
			public void onResponse(Call c, Response response)
			{
				try (ResponseBody body = response.body())
				{
					answered(response, body);
				}
				catch (RuntimeException e)
				{
					// A bug: the reply still ends, rather than wait forever. Only the type is logged, in case the
					// message quotes a header (the API key).
					log.warn("{}'s answer not read: {}", who, e.getClass().getName());
					fail(who + " sent an answer AI Chat couldn't read.");
				}
			}
		});
	}

	/** A later request (a retry or the next round), from a callback: a problem goes to the listener, not the thread. */
	void again()
	{
		if (pending.isCancelled())
		{
			return;
		}
		try
		{
			request();
		}
		catch (RuntimeException e)
		{
			// The exception's message can contain the API key: it isn't passed on or logged.
			fail(couldntSend);
		}
	}

	/** Sends the request again after {@code delay}. False if it has been tried enough; else this has dealt with it. */
	boolean retry(String why, long delay)
	{
		if (retries >= ChatApi.MAX_RETRIES)
		{
			return false;
		}
		retries++;
		log.debug("{}; trying again in {}ms", why, delay);
		if (!over.get() && !pending.isCancelled())
		{
			listener.onRetrying(why, ChatApi.seconds(delay));
		}
		if (!ChatApi.later(scheduler, pending, delay, this::again))
		{
			fail(why + ". Try again shortly.");
		}
		return true;
	}

	/**
	 * For an error answer that says to ask again later: does, or fails the reply if that's too long to wait. False if
	 * it's another kind of error, or it has been tried enough.
	 */
	boolean retriedStatus(Response response, String text)
	{
		int code = response.code();
		if (!ChatApi.retryableStatus(code, text) || retries >= ChatApi.MAX_RETRIES)
		{
			return false;
		}
		long delay = ChatApi.retryDelay(response.header("retry-after-ms"), response.header("retry-after"), retries + 1);
		String why = who + (code == 429 ? "'s rate limit was hit" : " is busy");
		if (delay > ChatApi.MAX_RETRY_WAIT_MS)
		{
			fail(why + "; it asked to wait " + ChatApi.waitText(delay) + ". Try again then.");
			return true;
		}
		return retry(why, delay);
	}

	/** The tools' results are in {@link #produced}: the model carries on from them. */
	void nextRound()
	{
		retries = 0;
		try
		{
			// Off the thread that ran the last tool, which may be one that mustn't wait on anything.
			scheduler.execute(this::again);
		}
		catch (RejectedExecutionException e)
		{
			fail(couldntSend);
		}
	}

	/**
	 * Counts what a response used, also one that broke off part way: it's billed. (One that's asked again was turned
	 * away, and isn't counted.) {@code answeredBy} is null if it didn't say.
	 */
	void bill(ChatApi.Usage used, String answeredBy)
	{
		usage.add(used);
		model = answeredBy != null ? answeredBy : model;
	}

	void finish(ChatApi.Reply reply)
	{
		if (!pending.isCancelled() && over.compareAndSet(false, true))
		{
			listener.onReply(reply);
		}
	}

	void fail(String message)
	{
		fail(new ChatApi.Failure(message));
	}

	/** Fails the reply, with the tokens its requests used so far. */
	void fail(ChatApi.Failure failure)
	{
		if (!pending.isCancelled() && over.compareAndSet(false, true))
		{
			failure.usage.add(usage);
			failure.model = model;
			listener.onError(failure);
		}
	}
}
