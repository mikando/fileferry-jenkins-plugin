# Contributing

Use JDK 21 and Maven 3.9. The CI matrix also exercises Java 25. Follow the [Jenkins build environment guide](https://www.jenkins.io/doc/developer/tutorial/prepare/) and allow Maven Central and the public Jenkins repository. Run the following commands from the repository root.

```sh
mvn clean verify
python3 scripts/check-dependencies.py
mvn hpi:run -Dhost=127.0.0.1
```

The first command builds the plugin and runs SpotBugs. The Python 3 script checks the built HPI and the required plugin dependencies against the current Jenkins Update Center warnings. It requires network access and covers Jenkins components only. Review dependencies and security advisories again before releasing. The HPI is written to `target/fileferry.hpi`.

Use the local development controller at [localhost](http://127.0.0.1:8080/jenkins/). Use a disposable home, keep access local and stop the controller with Ctrl+C when finished. Never point it at production data. Test the packaged HPI separately on a clean Jenkins instance with the required plugins installed.

## Install a release

1. Use Jenkins 2.580.3 or newer with a supported Java runtime. This plugin targets Java 21.
2. Download [fileferry.hpi from the 1.0.0 release](https://github.com/mikando/fileferry-jenkins-plugin/releases/download/v1.0.0/fileferry.hpi) or build it from source as described above. Install Pipeline: Step API, Credentials, Plain Credentials and Jackson 2 API through the Jenkins plugin manager. Upload `fileferry.hpi` under **Manage Jenkins → Plugins → Advanced settings** and restart if prompted.

## Manual verification

For an optional live check, first [save the app's upload token](README.md#save-your-fileferry-upload-token) as Jenkins Secret text. Run [the report example](examples/report.Jenkinsfile) in an isolated job with a dedicated test account. Enable `SHARE` to upload the report for one day using real credits. Anyone with access to the build log can use the printed link. Check **Shared files** after any failure. Keep credentials and live links out of source control.

## Changes

Describe how you verified the change and update the README and changelog. Keep controller credentials and proxy configuration off remote agents. Run file I/O through the agent workspace, use the job's credential context, and avoid logging external response bodies. Check the [security instructions](SECURITY.md) before filing a report.
