package com.foodlogistics.inventory;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;

public final class Issue161MysqlRace {
    private static final ThreadLocal<Runnable> ON_LOCK = new ThreadLocal<>();

    private Issue161MysqlRace() {}

    public static void inspect(String sql) {
        Runnable hook = ON_LOCK.get();
        if (hook != null && sql.toLowerCase(Locale.ROOT).contains("for update")) {
            ON_LOCK.remove();
            hook.run();
        }
    }

    public static <T> Outcome<T> run(JdbcTemplate jdbc, Callable<T> leader, Callable<T> follower) throws Exception {
        var beforeCommit = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var blocker = new AtomicLong();
        var waiter = new AtomicLong();
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> observe(leader, () -> {
                blocker.set(connectionId(jdbc));
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void beforeCommit(boolean readOnly) {
                        beforeCommit.countDown();
                        try {
                            assertThat(release.await(12, TimeUnit.SECONDS)).as("release leader").isTrue();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException(e);
                        }
                    }
                });
            }));
            try {
                if (!beforeCommit.await(6, TimeUnit.SECONDS)) {
                    throw new AssertionError("Leader never reached beforeCommit; result="
                            + (first.isDone() ? first.get() : "pending"));
                }
                var second = workers.submit(() -> observe(follower, () -> waiter.set(connectionId(jdbc))));
                String lock = null;
                long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
                while (System.nanoTime() < deadline && !second.isDone()) {
                    var waits = jdbc.queryForList("""
                            select concat(l.object_name, ':', coalesce(l.lock_data, '<none>'))
                            from performance_schema.data_lock_waits w
                            join performance_schema.data_locks l
                              on l.engine=w.engine and l.engine_lock_id=w.requesting_engine_lock_id
                            join performance_schema.threads requesting on requesting.thread_id=w.requesting_thread_id
                            join performance_schema.threads blocking on blocking.thread_id=w.blocking_thread_id
                            where l.object_schema=database() and l.lock_type='RECORD'
                              and requesting.processlist_id=? and blocking.processlist_id=?
                            """, String.class, waiter.get(), blocker.get());
                    if (!waits.isEmpty()) {
                        lock = waits.getFirst();
                        break;
                    }
                    LockSupport.parkNanos(Duration.ofMillis(20).toNanos());
                }
                release.countDown();
                var outcome = new Outcome<>(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS), lock);
                System.out.printf("ISSUE161_LOCK leader=%d follower=%d row=%s outcomes=%s%n",
                        blocker.get(), waiter.get(), lock, outcome);
                return outcome;
            } finally {
                release.countDown();
            }
        }
    }

    private static long connectionId(JdbcTemplate jdbc) {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
        assertThat(jdbc.queryForObject("select @@transaction_isolation", String.class)).isEqualTo("REPEATABLE-READ");
        return jdbc.queryForObject("select connection_id()", Long.class);
    }

    private static <T> T observe(Callable<T> request, Runnable hook) throws Exception {
        ON_LOCK.set(hook);
        try {
            return request.call();
        } finally {
            ON_LOCK.remove();
        }
    }

    public record Outcome<T>(T leader, T follower, String lock) {}
}
