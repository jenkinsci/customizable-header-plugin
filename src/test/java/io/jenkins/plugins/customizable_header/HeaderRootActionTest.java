package io.jenkins.plugins.customizable_header;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hudson.model.User;
import io.jenkins.plugins.customizable_header.logo.ImageLogo;
import jenkins.model.Jenkins;
import net.sf.json.JSONArray;
import net.sf.json.JSONObject;
import org.htmlunit.Page;
import org.htmlunit.html.HtmlPage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.MockAuthorizationStrategy;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;
import org.jvnet.hudson.test.recipes.LocalData;

@WithJenkins
public class HeaderRootActionTest {

  private JenkinsRule r;

  @BeforeEach
  void setUp(JenkinsRule r) {
    this.r = r;
    CustomHeaderConfiguration config = r.jenkins.getDescriptorByType(CustomHeaderConfiguration.class);
    ImageLogo imageLogo = new ImageLogo("/userContent/beekeeper.png");
    config.setEnabled(true);
    config.setLogo(imageLogo);
  }

  @Test
  void notAllowedReturns404() throws Exception {
    try (JenkinsRule.WebClient w = r.createWebClient()) {
      HtmlPage page = w.withThrowExceptionOnFailingStatusCode(false).goTo("customizable-header/fetch?u=config.xml");
      assertEquals(404, page.getWebResponse().getStatusCode());
    }
  }

  @Test
  @LocalData
  void canAccessLogo() throws Exception {
    try (JenkinsRule.WebClient w = r.createWebClient()) {
      w.withThrowExceptionOnFailingStatusCode(false).goTo("");
      Page image = w.withThrowExceptionOnFailingStatusCode(false).goTo("customizable-header/fetch?u=%2FuserContent%2Fbeekeeper.png", "image/png");
      assertEquals(200, image.getWebResponse().getStatusCode());
    }
  }

  @Test
  void systemMessagesAsJson() throws Exception {
    r.jenkins.setSecurityRealm(r.createDummySecurityRealm());
    r.jenkins.setAuthorizationStrategy(new MockAuthorizationStrategy().grant(Jenkins.READ).everywhere().to("alice"));
    SystemMessage info = new SystemMessage("Info message", SystemMessage.SystemMessageColor.info, null);
    info.setIncludeSymbol(true);
    SystemMessage danger = new SystemMessage("Danger message", SystemMessage.SystemMessageColor.danger, null);
    danger.setDismissible(false);
    CustomHeaderConfiguration.get().addSystemMessage(info);
    CustomHeaderConfiguration.get().addSystemMessage(danger);

    User alice = User.getById("alice", true);
    UserHeader userHeader = new UserHeader();
    userHeader.getDismissedMessages().add(info.getUid());
    alice.addProperty(userHeader);

    try (JenkinsRule.WebClient w = r.createWebClient().login("alice")) {
      JSONObject json = JSONObject.fromObject(w.goTo("customizable-header/systemMessages", "application/json")
          .getWebResponse().getContentAsString());
      assertTrue(json.getBoolean("canDismissOnServer"));
      JSONArray messages = json.getJSONArray("messages");
      assertEquals(2, messages.size());
      JSONObject first = messages.getJSONObject(0);
      assertEquals(info.getUid(), first.getString("uid"));
      assertEquals("info", first.getString("level"));
      assertEquals("Info message", first.getString("html"));
      assertTrue(first.getBoolean("includeSymbol"));
      assertTrue(first.getBoolean("dismissible"));
      assertTrue(first.getBoolean("dismissed"));
      assertEquals(info.getCreated(), first.getLong("created"));
      JSONObject second = messages.getJSONObject(1);
      assertEquals("danger", second.getString("level"));
      assertFalse(second.getBoolean("dismissible"));
      assertFalse(second.getBoolean("dismissed"));
    }

    // anonymous has no read permission
    try (JenkinsRule.WebClient w = r.createWebClient()) {
      Page page = w.withThrowExceptionOnFailingStatusCode(false).goTo("customizable-header/systemMessages", null);
      // Jenkins either responds with 403 or sends anonymous users to the login page; in no case are messages returned
      assertNotEquals("application/json", page.getWebResponse().getContentType());
      assertFalse(page.getWebResponse().getContentAsString().contains("Info message"));
    }
  }

  @Test
  void anonymousCannotDismissOnServer() throws Exception {
    CustomHeaderConfiguration.get().addSystemMessage(new SystemMessage("Info", SystemMessage.SystemMessageColor.info, null));
    try (JenkinsRule.WebClient w = r.createWebClient()) {
      JSONObject json = JSONObject.fromObject(w.goTo("customizable-header/systemMessages", "application/json")
          .getWebResponse().getContentAsString());
      assertFalse(json.getBoolean("canDismissOnServer"));
      assertEquals(1, json.getJSONArray("messages").size());
    }
  }
}
