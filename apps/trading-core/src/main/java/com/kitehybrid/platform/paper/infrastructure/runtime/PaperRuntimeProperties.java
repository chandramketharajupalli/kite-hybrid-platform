package com.kitehybrid.platform.paper.infrastructure.runtime;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

@ConfigurationProperties("paper.runtime")
public record PaperRuntimeProperties(@DefaultValue("false") boolean enabled,@DefaultValue("") String deploymentApproval,
        @DefaultValue("") String jdbcUrl,@DefaultValue("") String databaseUser,@DefaultValue("") String databasePassword,
        @DefaultValue("") String expectedSystemIdentifier,@DefaultValue("") String accountId,
        @DefaultValue("false") boolean autoInitializeAccount,@DefaultValue("") String calendarPath,
        @DefaultValue("") String calendarSha256,@DefaultValue("") String sessionDate){
    @ConstructorBinding
    public PaperRuntimeProperties { }
    public PaperRuntimeProperties(boolean enabled,String deploymentApproval,String jdbcUrl,String databaseUser,String databasePassword,
            String expectedSystemIdentifier,String accountId,boolean autoInitializeAccount){
        this(enabled,deploymentApproval,jdbcUrl,databaseUser,databasePassword,expectedSystemIdentifier,accountId,autoInitializeAccount,"","","");
    }
    @Override public String toString(){return "PaperRuntimeProperties[redacted]";}
}
