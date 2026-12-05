package io.github.beforeg.a1ex.app.config;

import io.github.beforeg.a1ex.app.schedule.ScheduledTaskService;
import io.github.beforeg.a1ex.infra.db.DatabaseMigrator;
import io.github.beforeg.a1ex.infra.notification.NotificationRepository;
import io.github.beforeg.a1ex.infra.schedule.ScheduledTaskRepository;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 定时任务的 Bean 装配与启动扫描。 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class ScheduleConfiguration {

    private static final Logger log = LoggerFactory.getLogger(ScheduleConfiguration.class);

    @Bean
    public ScheduledTaskRepository scheduledTaskRepository(
            DataSource dataSource, DatabaseMigrator databaseMigrator) {
        return new ScheduledTaskRepository(dataSource);
    }

    @Bean
    public NotificationRepository notificationRepository(
            DataSource dataSource, DatabaseMigrator databaseMigrator) {
        return new NotificationRepository(dataSource);
    }

    /** 启动后立刻扫一次：停机期间到期的任务补执行一次，之后按调度重新计算。 */
    @Bean
    public ApplicationRunner scheduledTaskStartupRunner(ScheduledTaskService service) {
        return args -> {
            int ran = service.runDue();
            if (ran > 0) {
                log.info("定时任务：启动时补执行了 {} 个到期任务", ran);
            }
        };
    }
}
