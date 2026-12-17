package io.jenkins.plugins.fileferry;

import hudson.FilePath;
import hudson.model.Run;
import hudson.model.TaskListener;
import java.io.IOException;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jenkinsci.plugins.workflow.steps.Step;
import org.jenkinsci.plugins.workflow.steps.StepContext;
import org.jenkinsci.plugins.workflow.steps.StepDescriptor;
import org.jenkinsci.plugins.workflow.steps.StepExecution;
import org.jenkinsci.plugins.workflow.steps.SynchronousNonBlockingStepExecution;

abstract class FerryStep extends Step {
    abstract Map<String, Object> execute(FileFerry service, StepContext context)
            throws IOException, InterruptedException;

    static <T> T required(StepContext context, Class<T> type) throws IOException, InterruptedException {
        return Objects.requireNonNull(context.get(type));
    }

    @Override
    public final StepExecution start(StepContext context) {
        return new Execution(context, this);
    }

    private static final class Execution extends SynchronousNonBlockingStepExecution<Map<String, Object>> {
        private static final long serialVersionUID = 1L;
        private final transient FerryStep step;

        Execution(StepContext context, FerryStep step) {
            super(context);
            this.step = step;
        }

        @Override
        protected Map<String, Object> run() throws Exception {
            return FileFerry.guarded(() -> step.execute(FileFerry.service(), getContext()));
        }
    }

    abstract static class DescriptorBase extends StepDescriptor {
        private final String function;
        private final String label;
        private final boolean workspace;

        DescriptorBase(String function, String label, boolean workspace) {
            this.function = function;
            this.label = label;
            this.workspace = workspace;
        }

        @Override
        public String getFunctionName() {
            return function;
        }

        @Override
        public String getDisplayName() {
            return label;
        }

        @Override
        public Set<? extends Class<?>> getRequiredContext() {
            return workspace
                    ? Set.of(Run.class, TaskListener.class, FilePath.class)
                    : Set.of(Run.class, TaskListener.class);
        }
    }
}
