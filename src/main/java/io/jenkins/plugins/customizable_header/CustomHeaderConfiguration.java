package io.jenkins.plugins.customizable_header;

import com.cloudbees.hudson.plugins.folder.AbstractFolder;
import com.cloudbees.hudson.plugins.folder.AbstractFolderProperty;
import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.BulkChange;
import hudson.Extension;
import hudson.Util;
import hudson.model.Descriptor;
import hudson.model.Item;
import hudson.model.Job;
import hudson.model.User;
import hudson.plugins.favorite.Favorites;
import hudson.util.FormValidation;
import io.jenkins.plugins.customizable_header.color.HeaderColor;
import io.jenkins.plugins.customizable_header.headers.ContextSelector;
import io.jenkins.plugins.customizable_header.headers.HeaderDescriptor;
import io.jenkins.plugins.customizable_header.headers.HeaderSelector;
import io.jenkins.plugins.customizable_header.headers.JenkinsHeaderSelector;
import io.jenkins.plugins.customizable_header.headers.JenkinsWrapperHeaderSelector;
import io.jenkins.plugins.customizable_header.headers.LogoSelector;
import io.jenkins.plugins.customizable_header.headers.SectionedHeaderSelector;
import io.jenkins.plugins.customizable_header.links.FolderLinks;
import io.jenkins.plugins.customizable_header.links.JobLinks;
import io.jenkins.plugins.customizable_header.logo.DefaultLogo;
import io.jenkins.plugins.customizable_header.logo.Icon;
import io.jenkins.plugins.customizable_header.logo.Logo;
import io.jenkins.plugins.customizable_header.logo.LogoDescriptor;
import io.jenkins.plugins.customizable_header.logo.Symbol;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import jenkins.appearance.AppearanceCategory;
import jenkins.model.GlobalConfiguration;
import jenkins.model.GlobalConfigurationCategory;
import jenkins.model.Jenkins;
import net.sf.json.JSONObject;
import org.kohsuke.stapler.Ancestor;
import org.kohsuke.stapler.DataBoundSetter;
import org.kohsuke.stapler.QueryParameter;
import org.kohsuke.stapler.Stapler;
import org.kohsuke.stapler.StaplerRequest2;
import org.kohsuke.stapler.verb.POST;

@Extension
@org.jenkinsci.Symbol("customHeader")
public class CustomHeaderConfiguration extends GlobalConfiguration {

  private static final Logger LOGGER = Logger.getLogger(CustomHeaderConfiguration.class.getName());
  private String title = "";

  private String cssResource;

  private String logoText = "Jenkins";

  private Logo logo = new Symbol("symbol-jenkins");

  private HeaderSelector header = new JenkinsWrapperHeaderSelector();

  private boolean enabled = false;

  private transient String cssResourceUrl;

  private HeaderColor headerColor = new HeaderColor("black", "white");

  private boolean thinHeader;

  private transient SystemMessage systemMessage;

  private final List<SystemMessage> systemMessages = new ArrayList<>();

  private List<AbstractLink> links = new ArrayList<>();

  private ContextAwareLogo contextAwareLogo;

  public CustomHeaderConfiguration() {
    load();
    // persist values that were initialized when loading data written by an older plugin version
    // (e.g. the creation time of system messages), otherwise they would be reset on each restart
    boolean needsSave;
    synchronized (systemMessages) {
      needsSave = systemMessages.stream().anyMatch(SystemMessage::isNeedsSave);
    }
    if (needsSave) {
      save();
    }
  }

  @NonNull
  @Override
  public GlobalConfigurationCategory getCategory() {
    return GlobalConfigurationCategory.get(AppearanceCategory.class);
  }

  @Override
  public boolean configure(StaplerRequest2 req, JSONObject json) throws FormException {
    boolean result = false;
    try (BulkChange bc = new BulkChange(this)) {
      links.clear();
      contextAwareLogo = null;
      synchronized (systemMessages) {
        systemMessages.clear();
        result = super.configure(req, json);
      }
      headerColor.setUserColors(false);
      bc.commit();
    } catch (IOException e) {
      LOGGER.log(Level.WARNING, "Failed to save " + getConfigFile(), e);
    }
    return result;
  }

  private void convertOldHeaders() {
    if (header instanceof ContextSelector cs) {
      contextAwareLogo = new ContextAwareLogo();
      contextAwareLogo.setShowFolderWeather(cs.isShowFolderWeather());
      contextAwareLogo.setShowJobWeather(cs.isShowJobWeather());
      contextAwareLogo.setSymbolMappingFile(cs.getSymbolMappingFile());
      header = new SectionedHeaderSelector();
    }
    if (header instanceof LogoSelector) {
      header = new SectionedHeaderSelector();
    }
    if (header instanceof JenkinsHeaderSelector) {
      header = new JenkinsWrapperHeaderSelector();
      enabled = false;
    }
  }

  public Object readResolve() {
    if (systemMessage != null) {
      systemMessages.add(systemMessage);
    }
    convertOldHeaders();
    headerColor.setUserColors(false);
    return this;
  }

  @Deprecated
  public SystemMessage getSystemMessage() {
    return systemMessage;
  }

  @Deprecated
  @DataBoundSetter
  public void setSystemMessage(SystemMessage systemMessage) {
    this.systemMessage = systemMessage;
  }

  public List<SystemMessage> getSystemMessages() {
    synchronized (systemMessages) {
      Set<String> currentUids = systemMessages.stream().map(SystemMessage::getUid).collect(Collectors.toSet());
      User user = User.current();
      if (user != null) {
        UserHeader userHeader = user.getProperty(UserHeader.class);
        if (userHeader != null) {
          if (userHeader.getDismissedMessages().removeIf(dismissedUid -> !currentUids.contains(dismissedUid))) {
            try {
              user.save();
            } catch (IOException e) {
              LOGGER.log(Level.WARNING, "Failed to save user properties", e);
            }
          };
        }
      }
      if (systemMessages.removeIf(sm -> sm.isExpired() || sm.getMessage() == null)) {
        save();
      }
    }
    return Collections.unmodifiableList(systemMessages);
  }

  @DataBoundSetter
  public void setSystemMessages(List<SystemMessage> systemMessages) {
    synchronized (this.systemMessages) {
      this.systemMessages.clear();
      this.systemMessages.addAll(systemMessages);
    }
    save();
  }

  public void addSystemMessage(SystemMessage message) {
    synchronized (systemMessages) {
      systemMessages.add(message);
    }
    save();
  }

  public void deleteSystemMessage(String id) {
    synchronized (systemMessages) {
      systemMessages.removeIf(sm -> sm.getUid().equals(id));
    }
    save();
  }

  public List<AbstractLink> getLinks() {
    return links;
  }

  @DataBoundSetter
  public void setLinks(List<AbstractLink> links) {
    this.links = links;
    save();
  }

  private boolean hasFavorites() {
    if (Jenkins.get().getPlugin("favorite") != null) {
      User user = User.current();
      if (user != null) {
        Iterable<Item> items = Favorites.getFavorites(user);
        return items.iterator().hasNext();
      }
    }
    return false;
  }

  private boolean hasAppLinks() {
    if (links == null) {
      return false;
    }
    return !links.isEmpty();
  }

  private boolean hasUserLinks() {
    User user = User.current();
    if (user != null) {
      UserHeader userHeader = user.getProperty(UserHeader.class);
      if (userHeader != null) {
        return userHeader.getLinks() != null && !userHeader.getLinks().isEmpty();
      }
    }
    return false;
  }

  public boolean hasContextLinks() {
    List<Ancestor> ancestors = new ArrayList<>(Stapler.getCurrentRequest2().getAncestors());
    for (Ancestor ancestor : ancestors) {
      Object obj = ancestor.getObject();
      if (obj instanceof Job<?, ?> job) {
        JobLinks jobLinks = job.getProperty(JobLinks.class);
        if (jobLinks != null) {
          return true;
        }
      }
      if (obj instanceof AbstractFolder<?> folder) {
        for (AbstractFolderProperty<?> prop: folder.getProperties()) {
          if (prop instanceof FolderLinks folderLinks) {
            if (!folderLinks.getLinks().isEmpty()) {
              return true;
            }
          }
        }
      }
    }
    return false;
  }

  public boolean hasLinks() {

    return Jenkins.get().hasPermission(Jenkins.READ) && (hasFavorites() || hasAppLinks() || hasUserLinks() || hasContextLinks());
  }

  public boolean isThinHeader() {
    User user = User.current();
    if (user != null) {
      UserHeader userHeader = user.getProperty(UserHeader.class);
      if (userHeader != null && userHeader.isEnabled()) {
        return userHeader.isThinHeader();
      }
    }
    return thinHeader;
  }

  @DataBoundSetter
  public void setContextAwareLogo(ContextAwareLogo contextAwareLogo) {
    this.contextAwareLogo = contextAwareLogo;
  }

  public ContextAwareLogo getContextAwareLogo() {
    return contextAwareLogo;
  }

  @DataBoundSetter
  public void setThinHeader(boolean thinHeader) {
    this.thinHeader = thinHeader;
    save();
  }

  @DataBoundSetter
  public void setHeader(HeaderSelector header) {
    this.header = header;
    convertOldHeaders();
    save();
  }

  public HeaderSelector getHeader() {
    return header;
  }

  @DataBoundSetter
  public void setEnabled(boolean enabled) {
    this.enabled = enabled;
    save();
  }

  public boolean isEnabled() {
    return enabled;
  }

  @DataBoundSetter
  public void setLogo(Logo logo) {
    this.logo = logo;
    save();
  }

  public Logo getLogo() {
    return logo;
  }

  public Logo getActiveLogo() {
    if (!isEnabled()) {
      return new DefaultLogo();
    }
    Logo logo = null;
    User user = User.current();
    ContextAwareLogo cal = contextAwareLogo;
    if (user != null) {
      UserHeader userHeader = user.getProperty(UserHeader.class);
      if (userHeader != null && userHeader.isEnabled()) {
        if (userHeader.getContextAwareLogo() != null) {
          cal = userHeader.getContextAwareLogo();
        }
      }
    }

    if (cal != null) {
      logo = cal.getLogo();
    }
    if (logo == null) {
      logo = this.logo;
    }
    return logo;
  }

  @DataBoundSetter
  public void setHeaderColor(HeaderColor headerColor) {
    this.headerColor = headerColor;
    save();
  }

  /**
   * The globally configured Headercolor.
   *
   * @return global headercolor.
   */
  public HeaderColor getHeaderColor() {
    return headerColor;
  }

  /**
   * The active header color. If the user has overwritten the colors those colors are used.
   *
   * @return the active header color
   */
  public HeaderColor getActiveHeaderColor() {
    User user = User.current();
    if (user != null) {
      UserHeader userHeader = user.getProperty(UserHeader.class);
      if (userHeader != null && userHeader.isEnabled()) {
        return userHeader.getHeaderColor();
      }
    }
    return headerColor;
  }

  public HeaderSelector getActiveHeader() {
    if (enabled) {
      return header;
    }
    return null;
  }

  @DataBoundSetter
  public void setLogoText(String logoText) {
    this.logoText = logoText;
    save();
  }

  public String getLogoText() {
    return logoText;
  }

  public static CustomHeaderConfiguration get() {
    return GlobalConfiguration.all().get(CustomHeaderConfiguration.class);
  }

  public String getTitle() {
    return title;
  }

  @DataBoundSetter
  public void setTitle(String title) {
    this.title = title;
    save();
  }

  public String getCssResource() {
    return Util.fixEmptyAndTrim(cssResource);
  }

  @DataBoundSetter
  public void setCssResource(String cssResource) {
    this.cssResource = cssResource;
    setCssResourceUrl();
    save();
  }

  private void setCssResourceUrl() {
    if (Util.fixEmptyAndTrim(cssResource) != null) {
      cssResourceUrl = cssResource;
    } else {
      cssResourceUrl = "";
    }
  }

  @NonNull
  public String getCssResourceUrl() {
    if (cssResourceUrl == null) {
      setCssResourceUrl();
    }
    return cssResourceUrl;
  }

//  public Logo defaultLogo() {
//    return new Symbol("symbol-jenkins");
//  }

  public List<Descriptor<Logo>> getLogoDescriptors() {
    return LogoDescriptor.all().stream()
        .filter(d -> !(d instanceof Icon.DescriptorImpl))
        .collect(Collectors.toList());
  }

  public List<Descriptor<HeaderSelector>> getHeaderDescriptors() {
    return HeaderDescriptor.all().stream()
        .filter(d -> !(d instanceof ContextSelector.DescriptorImpl) && !(d instanceof LogoSelector.DescriptorImpl)
            && !(d instanceof JenkinsHeaderSelector.DescriptorImpl))
        .collect(Collectors.toList());
  }

  @POST
  public FormValidation doCheckCssResource(@QueryParameter String value) throws Exception {
    if (value == null || value.isBlank()) {
      return FormValidation.ok();
    }
    try {
      URI uri = new URI(value);
      if (!uri.isAbsolute()) {
        Path filePath = HeaderRootAction.resolvePath(value);
        if (HeaderRootAction.isNotValidPath(filePath)) {
          return FormValidation.error("Relative path must be within the \"userContent\" directory under \"JENKINS_HOME\"");
        }
      } else {
        String scheme = uri.getScheme();
        if (!scheme.equals("http") && !scheme.equals("https")) {
          return FormValidation.error("Only HTTP and HTTPS URLs are supported");
        }
      }
      return FormValidation.ok();
    } catch (URISyntaxException e) {
      return FormValidation.error("Invalid URL: " + e.getMessage());
    }
  }

}
