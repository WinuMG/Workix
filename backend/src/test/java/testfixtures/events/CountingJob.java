package testfixtures.events;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.stereotype.Component;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A locked job that can be held open, to show that a second "server" skips it while it runs. Its state is read
 * through methods: the bean is a proxy (for the lock), and a proxy's fields are not the job's fields.
 */
@Component
public class CountingJob {

    public static final String LOCK_NAME = "fixture-counting-job";

    private final AtomicInteger runs = new AtomicInteger();
    private volatile CountDownLatch release = new CountDownLatch(0);

    public AtomicInteger runs() {
        return runs;
    }

    /** Runs started from now on block until {@code latch} is released. */
    public void holdRunsUntil(CountDownLatch latch) {
        release = latch;
    }

    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "PT1M", lockAtLeastFor = "PT0S")
    public void run() {
        body();
    }

    /** The job's work without the lock, for running it through another lock provider. */
    public void body() {
        runs.incrementAndGet();
        try {
            if (!release.await(30, TimeUnit.SECONDS)) {
                throw new IllegalStateException("test did not release the job");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
