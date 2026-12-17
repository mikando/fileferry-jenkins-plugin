package io.jenkins.plugins.fileferry;

import hudson.EnvVars;
import hudson.Extension;
import hudson.FilePath;
import hudson.Launcher;
import hudson.model.AbstractProject;
import hudson.model.EnvironmentContributingAction;
import hudson.model.InvisibleAction;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.tasks.BuildStepDescriptor;
import hudson.tasks.Builder;
import hudson.util.Secret;
import java.io.IOException;
import java.util.List;
import jenkins.tasks.SimpleBuildStep;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.DataBoundSetter;

public final class FileFerryBuilder extends Builder implements SimpleBuildStep {
    private final String credentialsId;
    private final String filePath;
    private int expirationDays = 1;
    private boolean directDownload = true;
    private String passwordCredentialsId;
    private String logoUrl;

    @DataBoundConstructor
    public FileFerryBuilder(String credentialsId, String filePath) {
        this.credentialsId = credentialsId;
        this.filePath = filePath;
    }

    public String getCredentialsId() {
        return credentialsId;
    }

    public String getFilePath() {
        return filePath;
    }

    public int getExpirationDays() {
        return expirationDays;
    }

    @DataBoundSetter
    public void setExpirationDays(int value) {
        expirationDays = value;
    }

    public boolean isDirectDownload() {
        return directDownload;
    }

    @DataBoundSetter
    public void setDirectDownload(boolean value) {
        directDownload = value;
    }

    public String getPasswordCredentialsId() {
        return passwordCredentialsId;
    }

    @DataBoundSetter
    public void setPasswordCredentialsId(String value) {
        passwordCredentialsId = value;
    }

    public String getLogoUrl() {
        return logoUrl;
    }

    @DataBoundSetter
    public void setLogoUrl(String value) {
        logoUrl = value;
    }

    private boolean exposeDownloadUrl;

    public boolean isExposeDownloadUrl() {
        return exposeDownloadUrl;
    }

    @DataBoundSetter
    public void setExposeDownloadUrl(boolean value) {
        exposeDownloadUrl = value;
    }

    @Override
    public void perform(Run<?, ?> run, FilePath workspace, EnvVars env, Launcher launcher, TaskListener listener)
            throws IOException, InterruptedException {
        var result = FileFerry.guarded(() -> FileFerry.service()
                .upload(
                        run,
                        workspace,
                        listener,
                        credentialsId,
                        filePath,
                        expirationDays,
                        directDownload,
                        passwordCredentialsId,
                        logoUrl));
        if (exposeDownloadUrl) {
            var links = (List<?>) result.get("downloadUrls");
            run.addAction(new Links(links.stream().map(Object::toString).toList()));
        }
    }

    public static final class Links extends InvisibleAction implements EnvironmentContributingAction {
        private final Secret urls;

        Links(List<String> links) {
            urls = Secret.fromString(String.join("\n", links));
        }

        @Override
        public void buildEnvironment(Run<?, ?> run, EnvVars env) {
            String value = urls.getPlainText();
            env.put("FILEFERRY_DOWNLOAD_URLS", value);
            if (!value.contains("\n")) env.put("FILEFERRY_DOWNLOAD_URL", value);
            else env.remove("FILEFERRY_DOWNLOAD_URL");
        }
    }

    @Extension
    public static final class DescriptorImpl extends BuildStepDescriptor<Builder> implements FileFerry.UploadFields {
        @Override
        public String getDisplayName() {
            return Messages.FileFerry_Upload();
        }

        @Override
        public boolean isApplicable(Class<? extends AbstractProject> type) {
            return true;
        }
    }
}
