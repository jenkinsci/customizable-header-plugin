package io.jenkins.plugins.customizable_header;

import com.cloudbees.hudson.plugins.folder.AbstractFolder;
import com.cloudbees.hudson.plugins.folder.AbstractFolderProperty;
import hudson.Extension;
import hudson.Util;
import hudson.model.Item;
import hudson.model.ItemGroup;
import hudson.model.Job;
import hudson.model.TopLevelItem;
import hudson.model.UnprotectedRootAction;
import hudson.model.User;
import hudson.plugins.favorite.Favorites;
import io.jenkins.plugins.customizable_header.headers.JenkinsWrapperHeaderSelector;
import io.jenkins.plugins.customizable_header.links.FolderLinks;
import io.jenkins.plugins.customizable_header.links.JobLinks;
import io.jenkins.plugins.customizable_header.logo.Symbol;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletResponse;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import jenkins.model.Jenkins;
import net.sf.json.JSONArray;
import net.sf.json.JSONObject;
import org.kohsuke.stapler.HttpResponse;
import org.kohsuke.stapler.HttpResponses;
import org.kohsuke.stapler.QueryParameter;
import org.kohsuke.stapler.StaplerRequest2;
import org.kohsuke.stapler.StaplerResponse2;
import org.kohsuke.stapler.export.ExportConfig;
import org.kohsuke.stapler.export.Exported;
import org.kohsuke.stapler.export.ExportedBean;
import org.kohsuke.stapler.export.Flavor;
import org.kohsuke.stapler.verb.GET;
import org.kohsuke.stapler.verb.POST;

/**
 * Allows to access the css for anonymous users.
 */
@Extension
public class HeaderRootAction implements UnprotectedRootAction {

  private static final Symbol star = new Symbol("symbol-star plugin-ionicons-api");

  @Override
  public String getIconFileName() {
    return null;
  }

  @Override
  public String getDisplayName() {
    return null;
  }

  @Override
  public String getUrlName() {
    return "customizable-header";
  }

  public boolean isEnabled() {
    return CustomHeaderConfiguration.get().isEnabled();
  }

  public boolean isJenkinsHeader() {
    return CustomHeaderConfiguration.get().getHeader() instanceof JenkinsWrapperHeaderSelector;
  }

  public String getBackgroundColor() {
    return CustomHeaderConfiguration.get().getActiveHeaderColor().getActiveBackgroundColor();
  }

  public String getColor() {
    return CustomHeaderConfiguration.get().getActiveHeaderColor().getActiveColor();
  }

  public boolean isThinHeader() {
    return  CustomHeaderConfiguration.get().isEnabled() && CustomHeaderConfiguration.get().isThinHeader();
  }

  @GET
  public void doFetch(@QueryParameter(value = "u") String url, StaplerRequest2 req, StaplerResponse2 rsp) throws IOException {
    String u = Util.fixEmptyAndTrim(url);
    if (u == null) {
      rsp.sendError(HttpServletResponse.SC_BAD_REQUEST, "Missing 'u' query parameter");
      return;
    }

    if (!RemoteAssetCache.isAllowed(u)) {
      rsp.sendError(HttpServletResponse.SC_NOT_FOUND, "The given url is not a valid asset: " + url);
      return;
    }

    URI uri = null;
    try {
      uri = new URI(url);
    } catch (URISyntaxException e) {
      rsp.sendError(HttpServletResponse.SC_BAD_REQUEST, "Invalid URL: " + url);
      return;
    }

    if (!uri.isAbsolute()) {
      Path filePath = resolvePath(url);
      if (isNotValidPath(filePath)) {
        rsp.sendError(HttpServletResponse.SC_BAD_REQUEST, "Invalid local path: " + url);
        return;
      }
      File file = filePath.toFile();
      if (file.isFile()) {
        try (InputStream in = Files.newInputStream(filePath)) {
          rsp.serveFile(req, in, file.lastModified(), -1, file.length(), file.getName());
          return;
        } catch (IOException | ServletException e) {
          rsp.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "Failed to serve file " + url);
          return;
        }
      }
      rsp.sendError(HttpServletResponse.SC_NOT_FOUND, "Requested local resource not found: " + url);
      return;
    }

    RemoteAssetCache.CachedResource cr = RemoteAssetCache.get(u);
    if (cr == null) {
      rsp.sendError(HttpServletResponse.SC_BAD_GATEWAY, "Failed to fetch remote asset: " + url);
      return;
    }

    // Same-origin caching headers for browsers and reverse proxies.
    rsp.setHeader("Cache-Control", "public, max-age=3600");
    rsp.setHeader("X-Content-Type-Options", "nosniff");
    rsp.setContentType(cr.contentType);
    rsp.setContentLength(cr.bytes.length);
    rsp.getOutputStream().write(cr.bytes);
  }

  private static Path getUserContentBasePath() throws IOException {
    File userContentDir = new File(Jenkins.get().getRootDir(), "userContent");
    return userContentDir.toPath().toRealPath();
  }

  public static Path resolvePath(String path) throws IOException {
    // Use the Jenkins userContent directory as the base for resolving paths.
    // Existing configurations that reference paths under "/userContent" will still be resolved correctly
    if (path.startsWith("/")) {
      path = path.substring(1);
    }

    if (path.startsWith("userContent/")) {
      path = path.substring("userContent/".length());
    }
    Path userContentPath = getUserContentBasePath();
    return userContentPath.resolve(path).toRealPath();
  }

  public static boolean isNotValidPath(Path path) throws IOException {
    Path userContentPath = getUserContentBasePath();
    Path normalizedPath = path.toRealPath();
    return !normalizedPath.startsWith(userContentPath);
  }

  @POST
  public HttpResponse doAddSystemMessage(@QueryParameter(fixEmpty = true) String message, @QueryParameter(fixEmpty = true) String level,
                                @QueryParameter String expireDate, @QueryParameter(fixEmpty = true) String id, @QueryParameter(fixEmpty = true) Boolean dismissible,
                                @QueryParameter(fixEmpty = true) Boolean includeSymbol) throws IOException {
    Jenkins.get().checkPermission(Jenkins.ADMINISTER);
    if (message == null || level == null) {
      throw HttpResponses.error(HttpServletResponse.SC_BAD_REQUEST, "Missing parameters: message and level are mandatory");
    }
    try {
      SystemMessage.SystemMessageColor lvl = SystemMessage.SystemMessageColor.valueOf(level);
      SystemMessage msg = new SystemMessage(message, lvl, id);
      msg.setExpireDate(expireDate);
      msg.setDismissible(dismissible);
      if (includeSymbol != null) {
        msg.setIncludeSymbol(includeSymbol);
      }
      CustomHeaderConfiguration config = CustomHeaderConfiguration.get();
      config.addSystemMessage(msg);
      return HttpResponses.text(msg.getUid());
    } catch (DateTimeParseException e) {
      throw HttpResponses.error(HttpServletResponse.SC_BAD_REQUEST, "expireDate is not properly formatted: " + expireDate);
    } catch (IllegalArgumentException e) {
      throw HttpResponses.error(HttpServletResponse.SC_BAD_REQUEST, "Unknown level: " + level);
    }
  }

  @POST
  public void doDeleteSystemMessage(@QueryParameter(fixEmpty = true) String id) throws IOException {
    Jenkins.get().checkPermission(Jenkins.ADMINISTER);
    if (id == null) {
      throw HttpResponses.error(HttpServletResponse.SC_BAD_REQUEST, "Missing parameters: id is mandatory");
    }
    CustomHeaderConfiguration config = CustomHeaderConfiguration.get();
    config.deleteSystemMessage(id);
  }


  /**
   * Returns the active system messages as JSON.
   * Used by the javascript to render the system messages dialog and to check for new messages.
   */
  @GET
  public void doSystemMessages(StaplerResponse2 rsp) throws IOException {
    Jenkins.get().checkPermission(Jenkins.READ);
    JSONArray messages = new JSONArray();
    for (SystemMessage sm : CustomHeaderConfiguration.get().getSystemMessages()) {
      if (sm.isExpired()) {
        continue;
      }
      JSONObject msg = new JSONObject();
      msg.put("uid", sm.getUid());
      msg.put("level", sm.getLevel() != null ? sm.getLevel().name() : SystemMessage.SystemMessageColor.info.name());
      msg.put("html", sm.getEscapedMessage());
      msg.put("includeSymbol", sm.isIncludeSymbol());
      msg.put("dismissible", Boolean.TRUE.equals(sm.getDismissible()));
      msg.put("dismissed", sm.isDismissed());
      msg.put("created", sm.getCreated());
      msg.put("expireDate", sm.getExpireDate());
      messages.add(msg);
    }
    JSONObject result = new JSONObject();
    result.put("canDismissOnServer", User.current() != null);
    result.put("messages", messages);
    rsp.setContentType("application/json;charset=UTF-8");
    rsp.setHeader("Cache-Control", "no-store");
    rsp.getWriter().write(result.toString());
  }

  @POST
  public void doDismissMessage(@QueryParameter String uid) throws IOException {
    User user = User.current();
    if (user != null) {
      UserHeader userHeader = user.getProperty(UserHeader.class);
      if (userHeader == null) {
        userHeader = new UserHeader();
        user.addProperty(userHeader);
      }
      userHeader.getDismissedMessages().add(uid);
      user.save();
    }
  }

  private static List<AppNavLink> getFavorites(User user) {
    String rootUrl = Jenkins.get().getRootUrl();
    Iterable<Item> items = Favorites.getFavorites(user);
    List<AppNavLink> favorites = new ArrayList<>();
    items.forEach(
        item -> {
          AppNavLink fav = new AppNavLink(rootUrl + item.getUrl(), item.getFullDisplayName(), star);
          fav.setColor("jenkins-!-color-yellow");
          favorites.add(fav);
        });
    favorites.sort(new Comparator<AppNavLink>() {
      @Override
      public int compare(AppNavLink o1, AppNavLink o2) {
        int labelCompare = o1.getLabel().compareToIgnoreCase(o2.getLabel());
        if (labelCompare != 0) {
          return labelCompare;
        }
        return o1.getUrl().compareTo(o2.getUrl());
      }
    });
    return favorites;
  }

  private static List<AppNavLink> getFavorites() {
    if (Jenkins.get().getPlugin("favorite") != null) {
      User user = User.current();
      if (user != null) {
        return getFavorites(user);
      }
    }
    return Collections.emptyList();
  }

  private static List<AbstractLink> getUserLinks() {
    User user = User.current();
    List<AbstractLink> links = null;
    if (user != null) {
      UserHeader userHeader = user.getProperty(UserHeader.class);
      if (userHeader != null) {
        links = userHeader.getLinks();
      }
    }
    if (links != null) {
      return links;
    }
    return Collections.emptyList();
  }

  private static List<AbstractLink> getContextLinks(String item) {
    List<AbstractLink> links = new ArrayList<>();
    if (item != null && !item.isEmpty()) {
      TopLevelItem topLevelItem = Jenkins.get().getItemByFullName(item, TopLevelItem.class);
      while (topLevelItem != null) {
        if (topLevelItem instanceof Job<?, ?> job) {
          JobLinks jobLinks = job.getProperty(JobLinks.class);
          if (jobLinks != null) {
            links.addAll(jobLinks.getLinks());
          }
        }
        if (topLevelItem instanceof AbstractFolder<?> folder) {
          for (AbstractFolderProperty<?> prop : folder.getProperties()) {
            if (prop instanceof FolderLinks folderLinks) {
              links.addAll(folderLinks.getLinks());
            }
          }
        }
        ItemGroup<?> parent = topLevelItem.getParent();
        if (parent instanceof TopLevelItem p) {
          topLevelItem = p;
        } else {
          break;
        }
      }
    }
    return links;
  }

  @ExportedBean
  static class Links implements HttpResponse {
    private String item;

    public Links(String item) {
      this.item = item;
    }

    @Exported(inline = true)
    public List<AbstractLink> getLinks() {

      List<AbstractLink> links = new ArrayList<>(CustomHeaderConfiguration.get().getLinks());
      List<AbstractLink> jobLinks = new ArrayList<>(getContextLinks(item));
      links.addAll(jobLinks);
      List<AbstractLink> userLinks = getUserLinks();
      if (!userLinks.isEmpty()) {
        if (!links.isEmpty() && !(links.get(links.size() - 1) instanceof LinkSeparator) && !(userLinks.get(0) instanceof LinkSeparator)) {
          links.add(new LinkSeparator());
        }
        links.addAll(userLinks);
      }
      List<AppNavLink> favorites = getFavorites();
      if (!favorites.isEmpty()) {
        if (!links.isEmpty() && !(links.get(links.size() - 1) instanceof LinkSeparator)) {
          LinkSeparator sep = new LinkSeparator();
          sep.setTitle("Favorites");
          links.add(sep);
        }
        links.addAll(favorites);
      }
      return links;
    }

    @Override
    public void generateResponse(StaplerRequest2 req, StaplerResponse2 rsp, Object o)
        throws IOException, ServletException {
      rsp.serveExposedBean(req, this, new ExportConfig().withFlavor(Flavor.JSON));
    }
  }

  @GET
  public Links doGetLinks(@QueryParameter String item) throws Exception {
    return new Links(item);
  }
}
