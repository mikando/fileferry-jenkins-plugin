<img src="docs/fileferry.svg" width="64" alt="FileFerry">

# FileFerry for Jenkins

Upload build artifacts to FileFerry and generate shareable download links directly from Jenkins pipelines. Use the links to deliver a release archive, report or APK to someone who has no Jenkins account.

The plugin is free to install. FileFerry API usage may require prepaid storage and download credits. No subscription is required. You pay only for what you use.

## Quick start

1. Use Jenkins 2.580.3 or newer with a supported Java runtime. This plugin targets Java 21. For Jenkinsfile builds install Pipeline, including Pipeline: Stage Step.
2. Download [fileferry.hpi from the 1.0.0 release](https://github.com/mikando/fileferry-jenkins-plugin/releases/download/v1.0.0/fileferry.hpi) or [build it from source](CONTRIBUTING.md). Install Pipeline: Step API, Credentials, Plain Credentials and Jackson 2 API through the Jenkins plugin manager. Upload `fileferry.hpi` under **Manage Jenkins → Plugins → Advanced settings** and restart if prompted.
3. [Save your FileFerry upload token](#save-your-fileferry-upload-token). In a Pipeline job, select **Pipeline Syntax → Snippet Generator → fileFerryUpload** to generate a call.

After your build produces `dist/application.zip`, add this stage inside a Declarative Pipeline with an agent.

```groovy
stage('Share artifact') {
    steps {
        script {
            def share = fileFerryUpload(
                credentialsId: 'fileferry-api-key',
                filePath: 'dist/application.zip',
                expirationDays: 7
            )
            env.FILEFERRY_DOWNLOAD_URL = share.downloadUrl
        }
    }
}
```

Use the returned value directly when possible. The example exports it for a later stage in a trusted job. Anyone with an unprotected link can download the file until it expires or is deleted. Keep links out of logs, public build summaries and pull request comments.

## Save your FileFerry upload token

Use the same setup on a local or company-managed Jenkins server. Sign in on your own device and enter the token once in Jenkins Credentials. The plugin uses a credential ID and needs no interactive sign-in during builds.

### 1. Get the token from FileFerry

1. Open the [FileFerry app](https://fileferry.tinysmartapps.com/) on Windows, Linux or Android and sign in to the account that should own the files and pay for usage.
2. Go to **Settings → Upload token**. Use the eye button or **Show upload token** to reveal the value.
3. Copy the complete token. If your client does not support selecting the value, use the Windows app. Hide it again after copying.

> The upload token is an API key that can also authorize downloads and deletion. Use a dedicated automation account. Keep the token out of Jenkinsfiles, job parameters, screenshots and logs.

### 2. Add a Jenkins credential

1. Open **Credentials** in the trusted folder that contains your jobs. For a shared credential, use **Manage Jenkins → Credentials → System → Global credentials (unrestricted)**. Ask your Jenkins administrator if you cannot add credentials.
2. Choose **Add Credentials**. Set **Kind** to **Secret text**. Select a scope available to the job.
3. Paste the token in **Secret**. Enter `fileferry-api-key` in **ID** and set a recognizable description, such as `FileFerry build reports`. Choose **Create**. Clear your clipboard after saving.

### 3. Check access

In **Pipeline Syntax → Snippet Generator → fileFerryUpload** or the Freestyle build step, select the credential under **FileFerry upload token** and choose **Test connection**. The check reads the credit balance without uploading a file. In a Jenkinsfile, use `credentialsId: 'fileferry-api-key'`. If you chose a different ID, change the examples accordingly.

To refresh an expired token, obtain a valid one from the app and update **Secret** on the existing credential. Keeping the ID preserves existing jobs. For password-protected downloads, add a separate Secret text credential for the recipient's password. Never use the upload token as the download password.

Manage credits and previously shared files in **Usage** and **Shared files** in the FileFerry app with the same account.

## Inputs

### fileFerryUpload

| Name | Required | Meaning |
| --- | --- | --- |
| `credentialsId` | Yes | ID of the Jenkins Secret text credential containing the FileFerry upload token |
| `filePath` | Yes | One non-empty regular file or a workspace-relative pattern |
| `expirationDays` | No | Whole days from 1 through 365. Defaults to 1. |
| `directDownload` | No | Defaults to `true`. Set to `false` for a FileFerry download page. |
| `passwordCredentialsId` | No | Secret text ID for the download password. Omit for no password. A selected missing or blank secret fails the build. |
| `logoUrl` | No | Public HTTPS image URL such as SVG or PNG. Sent in both modes. |

Use forward slashes even on Windows. Patterns match case sensitively. Use `*` for characters within a name, `?` for one character and `**` as a complete segment for zero or more directories. For example, `dist/**/*.zip` includes `dist/app.zip`. The step processes up to 1,000 matches in sorted path order. It fails on no matches. Avoid broad patterns that could include hidden files. Absolute paths, dot segments and symbolic links are excluded. Archive directories before sharing.

### Choose the download experience

| `directDownload` | Without a password | With a password |
| --- | --- | --- |
| `true` | Download directly | Enter the password first |
| `false` | Open the FileFerry page | Enter the password and open the FileFerry page |

The service decides when to display the logo. An unprotected direct download has no page to display it.

### Require a password

```groovy
def reports = fileFerryUpload(
    credentialsId: 'fileferry-api-key',
    filePath: 'reports/**/*.pdf',
    directDownload: false,
    passwordCredentialsId: 'customer-download-password',
    logoUrl: 'https://example.org/logo.svg'
)
echo "Shared ${reports.files.size()} reports."
```

## Outputs

| Upload result | Meaning |
| --- | --- |
| `downloadUrls` | List of shareable download links in file order, even for one match |
| `files` | List of maps with `filePath`, `fileName`, `fileSize` in bytes and `downloadUrl` |
| `downloadUrl`, `filePath`, `fileName`, `fileSize` | Also available at the top level for exactly one match |

Use the original returned URL for subsequent operations. The plugin does not estimate expiration timestamps or return upload tickets.

## fileFerryGetCredits

```groovy
def credits = fileFerryGetCredits(credentialsId: 'fileferry-api-key')
```

The result preserves FileFerry units. `remainingStorageByteDays` is the storage balance in byte-days underlying GB-day credits. `remainingBandwidthBytes` is the remaining download allowance in bytes. The step does not deduct credits or predict a charge.

Credit checks run on the controller without a workspace.

## Freestyle jobs

Under **Build Steps → Add build step → Upload files to FileFerry**, select the saved credential under **FileFerry upload token**, enter a file path or pattern and set the retention period. Leave **Expose links to subsequent build steps** off unless a trusted later step needs the links. When enabled, `FILEFERRY_DOWNLOAD_URLS` contains newline-separated links and `FILEFERRY_DOWNLOAD_URL` is set for one file. These environment variables are sensitive and are not automatically masked. Use `fileFerryGetCredits` in Pipeline to check the balance.

## Examples

| Jenkinsfile | Use case |
| --- | --- |
| [Weekly report](examples/report.Jenkinsfile) | Generate a sample report on Linux with a JDK. Enable `SHARE` to check credits, share it for one day and print the link in **Console Output**. |
| [Maven](examples/maven.Jenkinsfile) | Build a JAR on Linux and share it for seven days |
| [.NET](examples/dotnet.Jenkinsfile) | Publish and ZIP a Windows application with a Scripted Pipeline |
| [Android](examples/android.Jenkinsfile) | Share multiple release APKs on an Android build agent |
| [Customer delivery](examples/customer.Jenkinsfile) | Send a protected ZIP link privately with the Pipeline mail step |

Adapt agent labels, build tools, file paths and recipients to your job. The report example runs locally by default. When sharing is enabled, anyone who can read the build log can use the link until it expires. Remove the URL echo before using this demo with private files. For a new job, run it once to register the parameter, then use **Build with Parameters → SHARE**. Sharing uses storage credits. Recipients use download credits when they retrieve the report.

## How uploads work

The controller reserves each file over HTTPS at `gateway.ephemeral-files.appcache.net`. The agent uses a separate upload ticket to send chunks of up to 4 MiB to the assigned host under `*.ephemeral-files.appcache.net`. It compares SHA-256 digests before finishing. Progress appears in the build log. The account key and download password stay off the agent. Allow outbound HTTPS from both machines and use trusted agents with secure Jenkins remoting.

Connections time out after 20 seconds. API requests allow 120 seconds each. Quota and hash checks retry up to twice after transport failures or HTTP 429, 502, 503 or 504. Backoff starts at 0.5 seconds and doubles. If Retry-After requires more than 30 seconds, the step fails so the job can be scheduled later. The plugin never automatically replays a reservation, part upload or publication.

A failed operation fails the step. Earlier uploads in a batch can remain shared. Check **Shared files** before retrying, particularly after interruption, restart or agent loss. Transfers cannot resume and another run can consume additional credits.

## Support

See [security guidance](SECURITY.md) before reporting a problem. For general issues, include Jenkins, Java and plugin versions and a redacted example in the [issue tracker](https://github.com/mikando/fileferry-jenkins-plugin/issues).

[FileFerry](https://fileferry.tinysmartapps.com/) · [Contributing](CONTRIBUTING.md) · [Changelog](CHANGELOG.md) · [MIT license](LICENSE)
