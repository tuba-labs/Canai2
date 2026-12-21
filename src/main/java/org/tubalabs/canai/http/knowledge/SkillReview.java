package org.tubalabs.canai.http.knowledge;

import jakarta.servlet.http.HttpSession;
import java.util.UUID;
import org.springframework.web.util.WebUtils;
import org.tubalabs.canai.app.settings.BoardSkills.Review;
import org.tubalabs.canai.board.skills.InvalidSkill;

/** A one-use reference to the exact server-side proposal, scoped by session and board. */
record SkillReview(UUID key, Review review) {
  static SkillReview remember(HttpSession session, String id, Review review) {
    final SkillReview pending = new SkillReview(UUID.randomUUID(), review);
    synchronized (WebUtils.getSessionMutex(session)) {
      session.setAttribute("skills." + id, pending);
    }
    return pending;
  }

  static Review consume(HttpSession session, String id, String key) {
    synchronized (WebUtils.getSessionMutex(session)) {
      final String attribute = "skills." + id;
      if (!(session.getAttribute(attribute) instanceof SkillReview pending)
          || !pending.key().toString().equals(key)) {
        throw new InvalidSkill("Confirmation expired. Review your changes again.");
      }
      session.removeAttribute(attribute);
      return pending.review();
    }
  }
}
