package co.unicauca.edu.co.contables.commons.events;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import co.unicauca.edu.co.contables.commons.multitenancy.async.TenantAwareTaskDecorator;
import lombok.extern.slf4j.Slf4j;

/**
 * Executors dedicados para los listeners de Spring Events.
 *
 * <p>Reemplaza el comportamiento de los consumidores RabbitMQ previos: cada grupo
 * lógico tenía un único consumidor por cola, por lo que los eventos se procesaban
 * de forma asíncrona respecto de la petición HTTP, en orden y sin una transacción
 * ambiente. Cada executor es de un solo hilo para conservar ese orden, y usa
 * {@link TenantAwareTaskDecorator} para propagar el {@code TenantContext} capturado
 * al momento de publicar el evento.</p>
 */
@Configuration
@Slf4j
public class EventListenerAsyncConfig {

    public static final String ACCOUNTING_CATALOGUE_EXECUTOR = "accountingCatalogueEventsExecutor";
    public static final String DEBT_PAYMENTS_EXECUTOR = "debtPaymentsEventsExecutor";
    public static final String TREASURY_EXECUTOR = "treasuryEventsExecutor";
    public static final String NOTIFICATIONS_EXECUTOR = "notificationsEventsExecutor";
    public static final String NOTIFICATIONS_THIRD_EXECUTOR = "notificationsThirdEventsExecutor";
    public static final String KARDEX_EXECUTOR = "kardexEventsExecutor";
    public static final String PEPS_EXECUTOR = "pepsEventsExecutor";
    public static final String STOCK_EXECUTOR = "stockEventsExecutor";
    public static final String PRODUCT_USAGE_EXECUTOR = "productUsageEventsExecutor";
    public static final String USAGE_EXECUTOR = "usageEventsExecutor";

    private static final int QUEUE_CAPACITY = 1000;
    private static final int AWAIT_TERMINATION_SECONDS = 10;

    @Bean(name = ACCOUNTING_CATALOGUE_EXECUTOR)
    public ThreadPoolTaskExecutor accountingCatalogueEventsExecutor() {
        return orderedExecutor("event-accounting-catalogue-");
    }

    @Bean(name = DEBT_PAYMENTS_EXECUTOR)
    public ThreadPoolTaskExecutor debtPaymentsEventsExecutor() {
        return orderedExecutor("event-debt-payments-");
    }

    @Bean(name = TREASURY_EXECUTOR)
    public ThreadPoolTaskExecutor treasuryEventsExecutor() {
        return orderedExecutor("event-treasury-");
    }

    @Bean(name = NOTIFICATIONS_EXECUTOR)
    public ThreadPoolTaskExecutor notificationsEventsExecutor() {
        return orderedExecutor("event-notifications-");
    }

    @Bean(name = NOTIFICATIONS_THIRD_EXECUTOR)
    public ThreadPoolTaskExecutor notificationsThirdEventsExecutor() {
        return orderedExecutor("event-notifications-third-");
    }

    @Bean(name = KARDEX_EXECUTOR)
    public ThreadPoolTaskExecutor kardexEventsExecutor() {
        return orderedExecutor("event-kardex-");
    }

    @Bean(name = PEPS_EXECUTOR)
    public ThreadPoolTaskExecutor pepsEventsExecutor() {
        return orderedExecutor("event-peps-");
    }

    @Bean(name = STOCK_EXECUTOR)
    public ThreadPoolTaskExecutor stockEventsExecutor() {
        return orderedExecutor("event-stock-");
    }

    @Bean(name = PRODUCT_USAGE_EXECUTOR)
    public ThreadPoolTaskExecutor productUsageEventsExecutor() {
        return orderedExecutor("event-product-usage-");
    }

    @Bean(name = USAGE_EXECUTOR)
    public ThreadPoolTaskExecutor usageEventsExecutor() {
        return orderedExecutor("event-usage-");
    }

    private ThreadPoolTaskExecutor orderedExecutor(String threadNamePrefix) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(QUEUE_CAPACITY);
        executor.setThreadNamePrefix(threadNamePrefix);
        executor.setTaskDecorator(new TenantAwareTaskDecorator());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(AWAIT_TERMINATION_SECONDS);
        executor.setRejectedExecutionHandler((task, pool) ->
                log.error("Event listener executor [{}] rejected a task because its queue is full; "
                        + "the event will not be processed", threadNamePrefix));
        executor.initialize();
        return executor;
    }
}
