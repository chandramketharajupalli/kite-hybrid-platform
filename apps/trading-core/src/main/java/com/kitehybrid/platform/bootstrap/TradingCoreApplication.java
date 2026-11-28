package com.kitehybrid.platform.bootstrap;

import com.kitehybrid.platform.config.TradingProperties;
import com.kitehybrid.platform.config.DevelopmentDataSourceConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Import;

@SpringBootApplication(scanBasePackages = "com.kitehybrid.platform")
@EnableConfigurationProperties(TradingProperties.class)
@Import(DevelopmentDataSourceConfiguration.class)
public class TradingCoreApplication {
    public static void main(String[] args) {
        SpringApplication.run(TradingCoreApplication.class, args);
    }
}
