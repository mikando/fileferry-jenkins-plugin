package io.jenkins.plugins.fileferry;

import hudson.Extension;
import hudson.FilePath;
import hudson.model.Run;
import hudson.model.TaskListener;
import java.io.IOException;
import java.util.Map;
import org.jenkinsci.plugins.workflow.steps.StepContext;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.DataBoundSetter;

public final class UploadStep extends FerryStep {
    private final String credentialsId;
    private final String filePath;
    private int expirationDays = 1;
    private boolean directDownload = true;
    private String passwordCredentialsId;
    private String logoUrl;

    @DataBoundConstructor
    public UploadStep(String credentialsId, String filePath) {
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

    @Override
    Map<String, Object> execute(FileFerry service, StepContext context) throws IOException, InterruptedException {
        return service.upload(
                required(context, Run.class),
                required(context, FilePath.class),
                required(context, TaskListener.class),
                credentialsId,
                filePath,
                expirationDays,
                directDownload,
                passwordCredentialsId,
                logoUrl);
    }

    @Extension
    public static final class DescriptorImpl extends DescriptorBase implements FileFerry.UploadFields {
        public DescriptorImpl() {
            super("fileFerryUpload", Messages.FileFerry_Upload(), true);
        }
    }
}
