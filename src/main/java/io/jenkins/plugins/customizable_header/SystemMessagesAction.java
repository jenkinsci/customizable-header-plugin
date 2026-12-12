package io.jenkins.plugins.customizable_header;

import hudson.Extension;
import hudson.model.RootAction;
import java.util.List;
import jenkins.model.Jenkins;

/**
 * Primary action in the header that opens a dialog listing the active system messages.
 *
 * <p>The button is always rendered (for users with read permission) but hidden when there are no
 * active system messages that the user hasn't dismissed. The javascript periodically checks for new
 * messages and toggles the visibility of the button.
 */
@Extension
public class SystemMessagesAction implements RootAction {

  @Override
  public String getIconFileName() {
    return "symbol-megaphone-outline plugin-ionicons-api";
  }

  @Override
  public String getDisplayName() {
    return "System Messages";
  }

  @Override
  public String getUrlName() {
    return null;
  }

  @Override
  public boolean isPrimaryAction() {
    return true;
  }

  private static List<SystemMessage> getActiveMessages() {
    if (!Jenkins.get().hasPermission(Jenkins.READ)) {
      return List.of();
    }
    return CustomHeaderConfiguration.get().getSystemMessages().stream()
        .filter(sm -> !sm.isExpired() && !sm.isDismissed())
        .toList();
  }

  /**
   * Whether there are active system messages that the current user hasn't dismissed.
   *
   * @return {@code true} when the button should be visible
   */
  public boolean isVisible() {
    return !getActiveMessages().isEmpty();
  }

  /**
   * The severity used for the badge of the button.
   *
   * @return the highest severity of all active messages
   */
  public String getSeverity() {
    List<SystemMessage> messages = getActiveMessages();
    if (messages.stream().anyMatch(sm -> sm.getLevel() == SystemMessage.SystemMessageColor.danger)) {
      return "danger";
    }
    if (messages.stream().anyMatch(sm -> sm.getLevel() == SystemMessage.SystemMessageColor.warning)) {
      return "warning";
    }
    return "info";
  }
}
