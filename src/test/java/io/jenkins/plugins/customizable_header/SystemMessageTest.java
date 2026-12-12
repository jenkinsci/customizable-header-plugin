package io.jenkins.plugins.customizable_header;

import static io.jenkins.plugins.customizable_header.SystemMessage.DATE_INPUT_FORMATTER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.markup.MarkupFormatter;
import hudson.markup.RawHtmlMarkupFormatter;
import hudson.model.User;
import java.io.IOException;
import java.io.Writer;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.util.List;
import jenkins.model.Jenkins;
import org.htmlunit.html.HtmlElement;
import org.htmlunit.html.HtmlPage;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.MockAuthorizationStrategy;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;
import org.jvnet.hudson.test.recipes.LocalData;
import org.xml.sax.SAXException;

@WithJenkins
class SystemMessageTest {

  @Test
  void escapedMessage(@SuppressWarnings("unused") JenkinsRule r) {
    // save message
    SystemMessage saveMessage = new SystemMessage("Save message", SystemMessage.SystemMessageColor.success, null);
    assertEquals("Save message", saveMessage.getEscapedMessage());

    // expired message
    SystemMessage expiredMessage = new SystemMessage("Expired message", SystemMessage.SystemMessageColor.warning, null);
    expiredMessage.setExpireDate(LocalDateTime.now().minusHours(1).format(DATE_INPUT_FORMATTER));
    assertEquals("", expiredMessage.getEscapedMessage());

    // dangerous message with global formatter
    SystemMessage dangerousMessage  = new SystemMessage("<script>alert('PWND!')</script>", SystemMessage.SystemMessageColor.danger, null);
    assertEquals("&lt;script&gt;alert(&#039;PWND!&#039;)&lt;/script&gt;", dangerousMessage.getEscapedMessage());

    // dangerous message with OWASP formatter
    r.jenkins.setMarkupFormatter(RawHtmlMarkupFormatter.INSTANCE);
    assertEquals("", dangerousMessage.getEscapedMessage());

    // save message with broken formatter
    MarkupFormatter formatter = new MarkupFormatter() {
    @Override
    public void translate(String markup, @NonNull Writer output) throws IOException {
      throw new IOException("Oh no!");
    }
    };
    r.jenkins.setMarkupFormatter(formatter);
    assertEquals("", saveMessage.getEscapedMessage());
  }

  private static HtmlElement getButton(JenkinsRule.WebClient client) throws IOException, SAXException {
    client.getOptions().setJavaScriptEnabled(false);
    HtmlPage page = client.goTo("");
    return page.getHtmlElementById("ch-system-messages-button");
  }

  private static boolean isHidden(HtmlElement button) {
    return button.getAttribute("class").contains("jenkins-hidden");
  }

  @Test
  void buttonIsHiddenWithoutMessages(JenkinsRule r) throws IOException, SAXException {
    try (JenkinsRule.WebClient client = r.createWebClient()) {
      assertTrue(isHidden(getButton(client)));
    }
  }

  @Test
  void buttonIsVisibleWithMessage(JenkinsRule r) throws IOException, SAXException {
    SystemMessage message = new SystemMessage("This is a test message", SystemMessage.SystemMessageColor.warning, null);
    CustomHeaderConfiguration.get().addSystemMessage(message);
    try (JenkinsRule.WebClient client = r.createWebClient()) {
      HtmlElement button = getButton(client);
      assertFalse(isHidden(button));
      assertTrue(button.asXml().contains("jenkins-!-warning-color"));
      // messages are no longer rendered inline
      assertFalse(button.getPage().getWebResponse().getContentAsString().contains("This is a test message"));
    }
  }

  @Test
  void buttonIsHiddenWhenAllMessagesAreDismissed(JenkinsRule r) throws Exception {
    r.jenkins.setSecurityRealm(r.createDummySecurityRealm());
    r.jenkins.setAuthorizationStrategy(new MockAuthorizationStrategy().grant(Jenkins.READ).everywhere().to("alice"));
    SystemMessage dismissible = new SystemMessage("Dismissible", SystemMessage.SystemMessageColor.info, null);
    SystemMessage permanent = new SystemMessage("Permanent", SystemMessage.SystemMessageColor.danger, null);
    permanent.setDismissible(false);
    CustomHeaderConfiguration.get().addSystemMessage(dismissible);

    User alice = User.getById("alice", true);
    UserHeader userHeader = new UserHeader();
    userHeader.getDismissedMessages().add(dismissible.getUid());
    alice.addProperty(userHeader);

    try (JenkinsRule.WebClient client = r.createWebClient().login("alice")) {
      assertTrue(isHidden(getButton(client)));

      // non-dismissible messages keep the button visible
      CustomHeaderConfiguration.get().addSystemMessage(permanent);
      alice.getProperty(UserHeader.class).getDismissedMessages().add(permanent.getUid());
      HtmlElement button = getButton(client);
      assertFalse(isHidden(button));
      assertTrue(button.asXml().contains("jenkins-!-danger-color"));
    }
  }

  @Test
  void createdIsKeptOnConfigRoundtrip(JenkinsRule r) throws Exception {
    SystemMessage message = new SystemMessage("Message", SystemMessage.SystemMessageColor.info, null);
    message.setCreated(1000L);
    CustomHeaderConfiguration.get().addSystemMessage(message);
    r.configRoundtrip();
    List<SystemMessage> messages = CustomHeaderConfiguration.get().getSystemMessages();
    assertEquals(1, messages.size());
    assertEquals(message.getUid(), messages.get(0).getUid());
    assertEquals(1000L, messages.get(0).getCreated());
  }

  @Test
  void createdIsSetForNewMessages(@SuppressWarnings("unused") JenkinsRule r) {
    long before = System.currentTimeMillis();
    SystemMessage message = new SystemMessage("Message", SystemMessage.SystemMessageColor.info, null);
    assertNotNull(message.getCreated());
    assertTrue(message.getCreated() >= before);
  }

  @Test
  @LocalData
  void createdIsPersistedForMigratedMessages(JenkinsRule r) throws Exception {
    List<SystemMessage> messages = CustomHeaderConfiguration.get().getSystemMessages();
    assertEquals(1, messages.size());
    Long created = messages.get(0).getCreated();
    assertNotNull(created);
    String xml = Files.readString(r.jenkins.getRootDir().toPath()
        .resolve("io.jenkins.plugins.customizable_header.CustomHeaderConfiguration.xml"));
    assertTrue(xml.contains("<created>" + created + "</created>"), xml);
  }
}
