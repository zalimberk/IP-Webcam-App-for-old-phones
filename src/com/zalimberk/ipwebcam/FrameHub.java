package com.zalimberk.ipwebcam;

import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Fan-out hub: producers publish frames, each streaming client has a bounded queue.
 * When a queue is full the oldest frame is dropped so slow clients never stall the encoder.
 */
public final class FrameHub<T> {

    private final List<BlockingQueue<T>> subscribers = new CopyOnWriteArrayList<BlockingQueue<T>>();
    private final int capacity;

    public FrameHub(int capacity) {
        this.capacity = capacity;
    }

    public BlockingQueue<T> subscribe() {
        ArrayBlockingQueue<T> q = new ArrayBlockingQueue<T>(capacity);
        subscribers.add(q);
        return q;
    }

    public void unsubscribe(BlockingQueue<T> q) {
        subscribers.remove(q);
    }

    public void publish(T item) {
        for (BlockingQueue<T> q : subscribers) {
            while (q.remainingCapacity() == 0) {
                q.poll();
            }
            q.offer(item);
        }
    }

    public int subscriberCount() {
        return subscribers.size();
    }
}
