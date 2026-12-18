package co.unicauca.edu.co.contables.commons.events;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import co.unicauca.edu.co.contables.commons.multitenancy.utils.TenantContext;

@DisplayName("EventListenerAsyncConfig — executors ordenados para listeners")
class EventListenerAsyncConfigTest {

    @Test
    @DisplayName("todos los executors son de un solo hilo, con cola acotada y decorador de tenant")
    void allExecutorsAreOrderedSingleThreadPools() {
        EventListenerAsyncConfig config = new EventListenerAsyncConfig();
        ThreadPoolTaskExecutor debtPayments = config.debtPaymentsEventsExecutor();
        List<ThreadPoolTaskExecutor> executors = List.of(
                config.accountingCatalogueEventsExecutor(),
                debtPayments,
                config.treasuryEventsExecutor(),
                config.notificationsEventsExecutor(),
                config.notificationsThirdEventsExecutor(),
                config.kardexEventsExecutor(),
                config.pepsEventsExecutor(),
                config.stockEventsExecutor(),
                config.productUsageEventsExecutor(),
                config.usageEventsExecutor());

        try {
            for (ThreadPoolTaskExecutor executor : executors) {
                assertEquals(1, executor.getCorePoolSize());
                assertEquals(1, executor.getMaxPoolSize());
                assertEquals(1000, executor.getThreadPoolExecutor().getQueue().remainingCapacity());
            }

            TenantContext.setTenantId("tenant-events");
            AtomicReference<String> threadName = new AtomicReference<>();
            AtomicReference<String> tenantId = new AtomicReference<>();
            debtPayments.execute(() -> {
                threadName.set(Thread.currentThread().getName());
                tenantId.set(TenantContext.getTenantId());
            });

            await().atMost(Duration.ofSeconds(3)).untilAsserted(() -> assertNotNull(threadName.get()));
            assertTrue(threadName.get().startsWith("event-debt-payments-"),
                    () -> "Hilo inesperado: " + threadName.get());
            assertEquals("tenant-events", tenantId.get());
        } finally {
            TenantContext.clear();
            executors.forEach(ThreadPoolTaskExecutor::shutdown);
        }
    }
}
