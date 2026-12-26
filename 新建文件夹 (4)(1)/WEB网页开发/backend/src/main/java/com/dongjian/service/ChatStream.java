package com.dongjian.service;

import com.dongjian.ai.StreamControl;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * 模型学伴流转发：后台虚拟线程产出事件，Controller 先预读首事件决定响应头，再持续写出。
 */
public class ChatStream {

    private final BlockingQueue<ChatEvent> queue = new LinkedBlockingQueue<>();
    private final StreamControl control = new StreamControl();
    private ChatEvent first;

    public StreamControl control() {
        return control;
    }

    void put(ChatEvent event) {
        queue.offer(event);
    }

    public void setFirst(ChatEvent first) {
        this.first = first;
    }

    public ChatEvent first() {
        return first;
    }

    public ChatEvent next(long timeoutMs) throws InterruptedException {
        return queue.poll(timeoutMs, TimeUnit.MILLISECONDS);
    }

    public void cancel() {
        control.cancel();
    }
}
