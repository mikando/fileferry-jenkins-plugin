package io.jenkins.plugins.fileferry;

import com.cloudbees.plugins.credentials.CredentialsMatchers;
import com.cloudbees.plugins.credentials.CredentialsProvider;
import com.cloudbees.plugins.credentials.domains.DomainRequirement;
import com.cloudbees.plugins.credentials.domains.URIRequirementBuilder;
import hudson.AbortException;
import hudson.Extension;
import hudson.ExtensionList;
import hudson.ExtensionPoint;
import hudson.FilePath;
import hudson.model.Item;
import hudson.model.Job;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.model.queue.Tasks;
import hudson.util.FormValidation;
import hudson.util.ListBoxModel;
import io.jenkins.plugins.fileferry.api.Endpoints;
import io.jenkins.plugins.fileferry.api.Failure;
import io.jenkins.plugins.fileferry.api.FileFerryClient;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jenkinsci.plugins.plaincredentials.StringCredentials;
import org.kohsuke.stapler.AncestorInPath;
import org.kohsuke.stapler.QueryParameter;
import org.kohsuke.stapler.interceptor.RequirePOST;

/** Controller-side operations. Agent tasks never receive the account key or download password. */
@Extension
public final class FileFerry implements ExtensionPoint {
    private static final List<DomainRequirement> DOMAIN = URIRequirementBuilder.fromUri(
                    "https://gateway.ephemeral-files.appcache.net/")
            .build();
    private final FileFerryClient client = new FileFerryClient();

    static FileFerry service() {
        return ExtensionList.lookupSingleton(FileFerry.class);
    }

    private static String credential(Run<?, ?> run, String id) throws Failure {
        if (id == null || id.isBlank()) throw new Failure("Select a FileFerry Secret Text credential.");
        var found = CredentialsProvider.findCredentialById(id, StringCredentials.class, run, DOMAIN);
        if (found == null) throw new Failure("Secret Text credential not available to this build.");
        CredentialsProvider.track(run, found);
        return found.getSecret().getPlainText();
    }

    interface Operation {
        Map<String, Object> run() throws IOException, InterruptedException;
    }

    static Map<String, Object> guarded(Operation operation) throws AbortException, InterruptedException {
        try {
            return operation.run();
        } catch (Failure e) {
            throw new AbortException(e.getMessage());
        } catch (IOException | RuntimeException e) {
            if (Thread.interrupted()) throw new InterruptedException();
            throw new AbortException(
                    "FileFerry operation failed. Check the workspace, agent and network. Check Shared files before retrying.");
        }
    }

    Map<String, Object> upload(
            Run<?, ?> run,
            FilePath workspace,
            TaskListener log,
            String credentialsId,
            String filePath,
            int days,
            boolean direct,
            String passwordId,
            String logo)
            throws IOException, InterruptedException {
        String apiKey = Endpoints.key(credential(run, credentialsId));
        String password = passwordId == null || passwordId.isBlank() ? null : credential(run, passwordId);
        if (password != null && password.equals(apiKey))
            throw new Failure("Use a separate credential for the download password.");
        if (days < 1 || days > 365) throw new Failure("expirationDays must be between 1 and 365.");
        String logoUri = Endpoints.logo(logo);
        var entries = workspace.act(new Workspace.Scan(Workspace.relative(filePath, true)));
        var links = new ArrayList<String>();
        var files = new ArrayList<Map<String, Object>>();
        for (Workspace.Entry entry : entries) {
            if (Thread.interrupted()) throw new InterruptedException();
            String name = Workspace.relative(entry.fileName(), false);
            log.getLogger().println("FileFerry uploading file " + (links.size() + 1) + " of " + entries.size());
            var ticket = client.reserve(apiKey, name, entry.size(), days, direct, password, logoUri);
            var url = workspace.act(new Workspace.Upload(entry, ticket, client, log));
            if (!(ticket.base() + "download?id=" + ticket.objectId()).equals(url)) {
                throw new Failure("Unexpected FileFerry download URL.");
            }
            links.add(url);
            Map<String, Object> file = new LinkedHashMap<>();
            file.put("fileName", name);
            file.put("filePath", entry.name());
            file.put("fileSize", entry.size());
            file.put("downloadUrl", url);
            files.add(file);
            log.getLogger().println("FileFerry upload verified.");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("downloadUrls", links);
        result.put("files", files);
        if (files.size() == 1) result.putAll(files.get(0));
        return result;
    }

    Map<String, Object> credits(Run<?, ?> run, String credentialsId) throws IOException, InterruptedException {
        var balance = client.credits(credential(run, credentialsId));
        var result = new LinkedHashMap<String, Object>();
        result.put("remainingStorageByteDays", balance.remainingStorageByteDays());
        result.put("remainingBandwidthBytes", balance.remainingBandwidthBytes());
        return result;
    }

    private static boolean permitted(Job<?, ?> job) {
        return job instanceof hudson.model.Queue.Task
                && job.hasPermission(Item.CONFIGURE)
                && job.hasPermission(CredentialsProvider.USE_ITEM);
    }

    public interface CredentialFields {
        @RequirePOST
        default ListBoxModel doFillCredentialsIdItems(@AncestorInPath Job<?, ?> job) {
            var model = new ListBoxModel();
            if (!permitted(job)) return model;
            model.add("", "");
            model.addAll(CredentialsProvider.listCredentialsInItem(
                    StringCredentials.class,
                    job,
                    Tasks.getAuthenticationOf2((hudson.model.Queue.Task) job),
                    DOMAIN,
                    CredentialsMatchers.always()));
            return model;
        }

        @RequirePOST
        default FormValidation doTestConnection(@AncestorInPath Job<?, ?> job, @QueryParameter String credentialsId)
                throws InterruptedException {
            if (!permitted(job))
                return FormValidation.error("Job configuration and credential use permissions required.");
            var c = CredentialsProvider.findCredentialByIdInItem(
                    credentialsId,
                    StringCredentials.class,
                    job,
                    Tasks.getAuthenticationOf2((hudson.model.Queue.Task) job),
                    DOMAIN);
            if (c == null)
                return FormValidation.error(
                        "Select the Secret text credential containing your FileFerry upload token.");
            try {
                service().client.credits(c.getSecret().getPlainText());
                return FormValidation.ok("FileFerry confirmed access to account credits.");
            } catch (Failure | RuntimeException e) {
                return FormValidation.error(
                        "Check the upload token from FileFerry Settings, its expiration and the network.");
            }
        }
    }

    public interface UploadFields extends CredentialFields {
        @RequirePOST
        default ListBoxModel doFillPasswordCredentialsIdItems(@AncestorInPath Job<?, ?> job) {
            return doFillCredentialsIdItems(job);
        }

        @RequirePOST
        default FormValidation doCheckExpirationDays(@QueryParameter String value) {
            return FormValidation.validateIntegerInRange(value, 1, 365);
        }

        @RequirePOST
        default FormValidation doCheckFilePath(@AncestorInPath Job<?, ?> job, @QueryParameter String value) {
            if (job == null) return FormValidation.ok();
            job.checkPermission(Item.CONFIGURE);
            try {
                Workspace.relative(value, true);
                return FormValidation.ok();
            } catch (Failure e) {
                return FormValidation.error(e.getMessage());
            }
        }

        @RequirePOST
        default FormValidation doCheckLogoUrl(@AncestorInPath Job<?, ?> job, @QueryParameter String value) {
            if (job == null) return FormValidation.ok();
            job.checkPermission(Item.CONFIGURE);
            try {
                Endpoints.logo(value);
                return FormValidation.ok();
            } catch (Failure e) {
                return FormValidation.error(e.getMessage());
            }
        }
    }
}
