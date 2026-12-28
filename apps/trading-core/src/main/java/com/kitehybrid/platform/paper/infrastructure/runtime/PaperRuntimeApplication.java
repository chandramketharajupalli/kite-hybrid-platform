package com.kitehybrid.platform.paper.infrastructure.runtime;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.sql.init.SqlInitializationAutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import com.kitehybrid.platform.orb.infrastructure.NiftyOrbOperationalPaperConfiguration;
import com.kitehybrid.platform.paper.infrastructure.monitoring.PaperMonitoringConfiguration;

/** Dedicated explicit launcher. No component scan can discover broker/execution infrastructure. */
@Configuration(proxyBeanMethods=false) @Profile("paper")
@EnableAutoConfiguration(exclude={DataSourceAutoConfiguration.class,FlywayAutoConfiguration.class,SqlInitializationAutoConfiguration.class,
        RedisAutoConfiguration.class,RedisRepositoriesAutoConfiguration.class,UserDetailsServiceAutoConfiguration.class})
@Import({PaperRuntimeConfiguration.class,PaperMonitoringConfiguration.class,PaperRuntimeSchedulingConfiguration.class,
        NiftyOrbOperationalPaperConfiguration.class})
public class PaperRuntimeApplication{
    public static void main(String[]args){SpringApplication.run(PaperRuntimeApplication.class,args);}
}
