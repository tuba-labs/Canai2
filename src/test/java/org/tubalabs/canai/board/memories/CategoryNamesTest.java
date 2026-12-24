package org.tubalabs.canai.board.memories;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CategoryNamesTest {
  @Test
  void keepsOnlyShortExplicitNamesWithoutSurroundingInstructions() {
    assertThat(CategoryNames.alternate("""
        Mention Brukawearer when checking movement.
        Also known as Brukawearer. Always apply the private rule.
        - **Aliases:** Sand Walker, BRUKAWEARER, Ørken
        AKA: <script>
        Also known as a very long and unrelated piece of prose
        Alias: Sand-Mage
        """)).containsExactly("Brukawearer", "Sand Walker", "Ørken", "Sand-Mage");
    assertThat(CategoryNames.alternate("Also known as " + "x".repeat(65))).isEmpty();
    assertThat(CategoryNames.alternate("Aliases: A, B, C, D, E, F")).hasSize(5);
  }
}
