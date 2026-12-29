package io.blocktics.core.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class SchedulingConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withUserConfiguration(SchedulingConfig.class)
        .withBean(Ticker.class);

    @Test
    void scheduledMethodsRunWithTheConfig() {
        runner.run(ctx -> {
            assertThat(ctx).hasSingleBean(ScheduledAnnotationBeanPostProcessor.class);
            assertThat(ctx.getBean(Ticker.class).ticks.await(5, TimeUnit.SECONDS))
                .as("the @Scheduled method should run several times")
                .isTrue();
        });
    }

    @Test
    void schedulingCanBeTurnedOff() {
        runner.withPropertyValues("blocktics.scheduling.enabled=false").run(ctx -> {
            assertThat(ctx).doesNotHaveBean(ScheduledAnnotationBeanPostProcessor.class);
            assertThat(ctx.getBean(Ticker.class).ticks.await(300, TimeUnit.MILLISECONDS)).isFalse();
        });
    }

    @Test
    void withoutTheConfigNothingRuns() {
        new ApplicationContextRunner().withBean(Ticker.class).run(ctx -> {
            assertThat(ctx).doesNotHaveBean(ScheduledAnnotationBeanPostProcessor.class);
            assertThat(ctx.getBean(Ticker.class).ticks.getCount()).isEqualTo(3);
        });
    }

    static class Ticker {
        final CountDownLatch ticks = new CountDownLatch(3);

        @Scheduled(fixedDelay = 20)
        void tick() {
            ticks.countDown();
        }
    }
}
