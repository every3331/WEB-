package com.dongjian.ai;

import java.io.IOException;
import java.io.InputStream;

/**
 * 允许调用方取消正在读取的上游 SSE 流（例如客户端断开或首事件超时）。
 */
public class StreamControl {

    private volatile InputStream input;
    private volatile boolean cancelled;

    void attach(InputStream in) {
        this.input = in;
        if (cancelled) {
            closeQuietly(in);
        }
    }

    void detach(InputStream in) {
        if (this.input == in) {
            this.input = null;
        }
    }

    public void cancel() {
        cancelled = true;
        closeQuietly(input);
        input = null;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    private static void closeQuietly(InputStream in) {
        if (in != null) {
            try {
                in.close();
            } catch (IOException ignored) {
                // ignore
            }
        }
    }
}
