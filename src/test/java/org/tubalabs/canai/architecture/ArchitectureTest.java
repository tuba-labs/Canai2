package org.tubalabs.canai.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

@AnalyzeClasses(locations = ProductionClasses.class)
class ArchitectureTest {

  @ArchTest
  static final ArchRule trixnityStaysBehindMatrixAdapter =
      noClasses().that().resideOutsideOfPackage("..integration.notification.matrix.trixnity..")
          .should().dependOnClassesThat().resideInAPackage("de.connect2x.trixnity..");

  @ArchTest
  static final ArchRule springFieldsAreNotInjected =
      fields().should().notBeAnnotatedWith(Autowired.class)
          .andShould().notBeAnnotatedWith(Value.class)
          .because("constructor parameters show what a class needs to work");
}
