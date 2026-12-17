package io.jenkins.plugins.fileferry;

import hudson.Extension;
import hudson.model.Run;
import java.io.IOException;
import java.util.Map;
import org.jenkinsci.plugins.workflow.steps.StepContext;
import org.kohsuke.stapler.DataBoundConstructor;

public final class GetCreditsStep extends FerryStep {
    private final String credentialsId;

    @DataBoundConstructor
    public GetCreditsStep(String credentialsId) {
        this.credentialsId = credentialsId;
    }

    public String getCredentialsId() {
        return credentialsId;
    }

    @Override
    Map<String, Object> execute(FileFerry service, StepContext context) throws IOException, InterruptedException {
        return service.credits(required(context, Run.class), credentialsId);
    }

    @Extension
    public static final class DescriptorImpl extends DescriptorBase implements FileFerry.CredentialFields {
        public DescriptorImpl() {
            super("fileFerryGetCredits", Messages.FileFerry_Credits(), false);
        }
    }
}
