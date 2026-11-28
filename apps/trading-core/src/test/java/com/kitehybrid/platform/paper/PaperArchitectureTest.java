package com.kitehybrid.platform.paper;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

class PaperArchitectureTest {
    @Test void paperHasNoBrokerExecutionInfrastructureOrNetworkCapabilities() {
        var classes = new ClassFileImporter().withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages("com.kitehybrid.platform.paper");
        noClasses().that().resideInAnyPackage("..paper.domain..", "..paper.application..")
                .should().dependOnClassesThat().resideInAnyPackage("..broker..", "..infrastructure..",
                "..order.application..", "..order.infrastructure..", "..operator..", "org.springframework..",
                "java.net..", "java.sql..", "java.io..").check(classes);
        noClasses().that().resideInAPackage("..paper.domain..")
                .should().dependOnClassesThat().resideInAPackage("..application..").check(classes);
        noClasses().that().resideInAPackage("..paper.infrastructure..")
                .should().dependOnClassesThat().resideInAnyPackage("..broker..", "..order.application..",
                        "..order.infrastructure..", "..operator..", "java.net..").check(classes);
    }
}
