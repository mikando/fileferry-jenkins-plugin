package io.jenkins.plugins.fileferry;

import static io.jenkins.plugins.fileferry.api.MockService.*;
import static org.junit.jupiter.api.Assertions.*;

import com.cloudbees.plugins.credentials.CredentialsScope;
import com.cloudbees.plugins.credentials.SystemCredentialsProvider;
import hudson.ExtensionList;
import hudson.FilePath;
import hudson.model.FreeStyleProject;
import hudson.model.Item;
import hudson.model.Result;
import hudson.model.TaskListener;
import hudson.security.ACL;
import hudson.util.Secret;
import io.jenkins.plugins.fileferry.api.MockService;
import java.util.Set;
import java.util.stream.Collectors;
import org.jenkinsci.plugins.plaincredentials.impl.StringCredentialsImpl;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.steps.StepDescriptor;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.MockAuthorizationStrategy;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

@WithJenkins
class IntegrationTest {
    @Test
    void pipelineAndFreestyle(JenkinsRule j) throws Exception {
        assertNotNull(j.jenkins.getPluginManager().getPlugin("fileferry"));
        var names = StepDescriptor.all().stream()
                .map(StepDescriptor::getFunctionName)
                .collect(Collectors.toSet());
        assertEquals(
                Set.of("fileFerryUpload", "fileFerryGetCredits"),
                names.stream().filter(name -> name.startsWith("fileFerry")).collect(Collectors.toSet()));
        var creds = SystemCredentialsProvider.getInstance().getCredentials();
        creds.add(new StringCredentialsImpl(CredentialsScope.GLOBAL, "api", "Key", Secret.fromString(KEY)));
        creds.add(new StringCredentialsImpl(CredentialsScope.GLOBAL, "pwd", "Password", Secret.fromString(PASSWORD)));
        creds.add(new StringCredentialsImpl(
                CredentialsScope.SYSTEM, "system", "Hidden", Secret.fromString("unavailable")));
        try (var mock = new MockService()) {
            var extensions = ExtensionList.lookup(FileFerry.class);
            extensions.remove(FileFerry.service());
            extensions.add(new FileFerry(mock.client()));
            assertEquals(1, extensions.size());
            var agent = j.createOnlineSlave();
            var p = j.createProject(WorkflowJob.class, "remote");
            p.setDefinition(new CpsFlowDefinition("""
                    node('%s') {
                        writeFile file: 'dist/a.txt', text: 'hello'
                        writeFile file: 'dist/b.txt', text: 'world'
                        def r = fileFerryUpload credentialsId: 'api', filePath: 'dist/**/*.txt', expirationDays: 7,
                            directDownload: false, logoUrl: 'https://example.org/brand.svg', passwordCredentialsId: 'pwd'
                        if (r.downloadUrls.size() != 2 || r.files[0].fileName != 'a.txt' || r.files[1].fileSize != 5) error 'multi'
                        def one = fileFerryUpload credentialsId: 'api', filePath: 'dist/a.txt'
                        if (one.downloadUrl != one.downloadUrls[0] || one.fileName != 'a.txt') error 'single'
                    }
                    def q = fileFerryGetCredits credentialsId: 'api'
                    if (q.remainingStorageByteDays != 12000000000L || q.remainingBandwidthBytes != 4000000000L) error 'balance'
                    """.formatted(agent.getNodeName()), true));
            var run = j.assertBuildStatusSuccess(p.scheduleBuild2(0));
            String output = JenkinsRule.getLog(run);
            for (String sensitive :
                    new String[] {KEY, PASSWORD, "mock-upload-key", "private-object-", "https://012345"}) {
                assertFalse(output.contains(sensitive));
            }
            assertTrue(output.contains("FileFerry upload verified"));
            assertEquals(3, mock.sizes.size());
            assertEquals(1, mock.reservation.get("daysToExpire").intValue());
            assertFalse(mock.reservation.has("whiteLabelId"));
            assertFalse(mock.reservation.has("password"));
            FreeStyleProject job = j.createFreeStyleProject();
            var builder = new FileFerryBuilder("api", "result.bin");
            builder.setExpirationDays(3);
            builder.setDirectDownload(false);
            builder.setPasswordCredentialsId("pwd");
            builder.setExposeDownloadUrl(true);
            job.getBuildersList().add(builder);
            j.configRoundtrip(job);
            try (var browser = j.createWebClient()) {
                var page = browser.goTo(job.getUrl() + "configure").asNormalizedText();
                assertTrue(page.contains("FileFerry upload token"));
                assertTrue(page.contains("Jenkins Secret text"));
                assertFalse(page.contains(KEY));
                assertFalse(page.contains(PASSWORD));
            }
            assertFalse(job.getConfigFile().asString().contains(PASSWORD));
            assertFalse(job.getConfigFile().asString().contains(KEY));
            FilePath ws = j.jenkins.getWorkspaceFor(job);
            ws.child("result.bin").write("data", "UTF-8");
            var free = j.buildAndAssertSuccess(job);
            assertTrue(free.getEnvironment(TaskListener.NULL)
                    .get("FILEFERRY_DOWNLOAD_URL")
                    .startsWith(BASE));
            assertFalse(free.getLog(100).toString().contains("private-object-"));
            assertEquals("FileFerry", mock.reservation.get("whiteLabelId").asText());
            assertEquals(PASSWORD, mock.reservation.get("password").asText());
            assertEquals(3, mock.reservation.get("daysToExpire").intValue());
            for (String id : new String[] {"missing", "system"}) {
                p.setDefinition(new CpsFlowDefinition("fileFerryGetCredits credentialsId: '" + id + "'", true));
                j.assertLogContains("not available", j.assertBuildStatus(Result.FAILURE, p.scheduleBuild2(0)));
            }
            var descriptor = new UploadStep.DescriptorImpl();
            assertTrue(descriptor.doFillCredentialsIdItems(job).stream().anyMatch(it -> it.value.equals("api")));
            assertEquals(hudson.util.FormValidation.Kind.OK, descriptor.doTestConnection(job, "api").kind);
            var snippet =
                    org.jenkinsci.plugins.workflow.cps.Snippetizer.object2Groovy(new UploadStep("api", "file.zip"));
            assertTrue(snippet.contains("fileFerryUpload") && snippet.contains("file.zip"));
            mock.block = true;
            p.setDefinition(new CpsFlowDefinition("""
                    node('%s') {
                        writeFile file: 'cancelled.txt', text: 'cancel me'
                        fileFerryUpload credentialsId: 'api', filePath: 'cancelled.txt'
                    }
                    """.formatted(agent.getNodeName()), true));
            var active = p.scheduleBuild2(0).waitForStart();
            try {
                assertTrue(mock.entered.await(30, java.util.concurrent.TimeUnit.SECONDS));
                active.doStop();
                j.assertBuildStatus(Result.ABORTED, j.waitForCompletion(active));
            } finally {
                mock.release.countDown();
            }
            j.jenkins.setSecurityRealm(j.createDummySecurityRealm());
            j.jenkins.setAuthorizationStrategy(new MockAuthorizationStrategy()
                    .grant(jenkins.model.Jenkins.READ, Item.READ)
                    .everywhere()
                    .to("viewer"));
            try (var ignored = ACL.as2(hudson.model.User.getById("viewer", true).impersonate2())) {
                assertTrue(descriptor.doFillCredentialsIdItems(job).isEmpty());
                assertEquals(hudson.util.FormValidation.Kind.ERROR, descriptor.doTestConnection(job, "api").kind);
            }
        }
    }
}
