package com.charron.api.config;

import com.charron.api.security.sandbox.application.SandboxMaintenanceService;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import java.util.Objects;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(
        name = {
                "charron.sandbox.datasource.enabled",
                "charron.sandbox.lifecycle.enabled",
                "charron.sandbox.recovery.enabled"
        },
        havingValue = "true"
)
public class SandboxRecoverySchedulingConfig {

    @Bean("sandboxRecoveryTaskScheduler")
    public ThreadPoolTaskScheduler sandboxRecoveryTaskScheduler() {

        ThreadPoolTaskScheduler scheduler =
                new ThreadPoolTaskScheduler();

        scheduler.setPoolSize(1);

        scheduler.setThreadNamePrefix(
                "charron-sandbox-recovery-"
        );

        scheduler.setRemoveOnCancelPolicy(true);

        scheduler.setContinueExistingPeriodicTasksAfterShutdownPolicy(
                false
        );

        scheduler.setExecuteExistingDelayedTasksAfterShutdownPolicy(
                false
        );

        scheduler.setWaitForTasksToCompleteOnShutdown(false);

        scheduler.setAwaitTerminationSeconds(30);

        return scheduler;
    }

    @Bean
    public SandboxRecoveryTask sandboxRecoveryTask(
            SandboxMaintenanceService maintenanceService,

            @Value("${charron.sandbox.recovery.workspace-batch-size:25}")
            int workspaceBatchSize,

            @Value("${charron.sandbox.recovery.authorization-batch-size:1000}")
            int authorizationBatchSize
    ) {

        return new SandboxRecoveryTask(
                maintenanceService,
                workspaceBatchSize,
                authorizationBatchSize
        );
    }

    public static final class SandboxRecoveryTask
            implements SmartInitializingSingleton {

        private final SandboxMaintenanceService
                maintenanceService;

        private final int workspaceBatchSize;

        private final int authorizationBatchSize;

        public SandboxRecoveryTask(
                SandboxMaintenanceService maintenanceService,
                int workspaceBatchSize,
                int authorizationBatchSize
        ) {

            this.maintenanceService =
                    Objects.requireNonNull(maintenanceService);

            if (workspaceBatchSize < 1
                    || workspaceBatchSize > 100) {

                throw new IllegalArgumentException(
                        "Invalid workspace recovery batch size"
                );
            }

            if (authorizationBatchSize < 1
                    || authorizationBatchSize > 1000) {

                throw new IllegalArgumentException(
                        "Invalid authorization cleanup batch size"
                );
            }

            this.workspaceBatchSize = workspaceBatchSize;

            this.authorizationBatchSize =
                    authorizationBatchSize;
        }

        @Override
        public void afterSingletonsInstantiated() {

            var result = maintenanceService.execute(
                    workspaceBatchSize,
                    authorizationBatchSize
            );

            if (!result.successful()) {

                throw new IllegalStateException(
                        "Initial sandbox maintenance failed"
                );
            }
        }

        @Scheduled(
                scheduler = "sandboxRecoveryTaskScheduler",
                fixedDelayString =
                        "${charron.sandbox.recovery.fixed-delay-ms:30000}",
                initialDelayString =
                        "${charron.sandbox.recovery.initial-delay-ms:30000}"
        )
        public void recover() {

            maintenanceService.execute(
                    workspaceBatchSize,
                    authorizationBatchSize
            );
        }
    }
}