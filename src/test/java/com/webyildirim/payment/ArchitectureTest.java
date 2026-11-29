package com.webyildirim.payment;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * The layout rules from ADR-0003, checked on every build. If one of these fails, the fix is
 * almost always to move code, not to loosen the rule.
 */
@AnalyzeClasses(packages = "com.webyildirim.payment", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule domain_is_plain_java = classes()
            .that().resideInAPackage("..payment.domain..")
            .should().onlyDependOnClassesThat().resideInAnyPackage("java..", "..payment.domain..")
            .because("the domain must not know about frameworks, databases or HTTP");
}
