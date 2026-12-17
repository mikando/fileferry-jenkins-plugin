# Security

## Report a vulnerability privately

Follow the [Jenkins security reporting process](https://www.jenkins.io/security/reporting/) for a Jenkins-hosted release. Before hosting, use the source repository's private vulnerability reporting feature if enabled, or contact the maintainer privately through a verified project channel. Do not open a public issue with vulnerability details. Include affected versions and a minimal reproduction using dummy data.

## Protect jobs and files

- The FileFerry **Upload token** is the account API key. Follow the [manual credential setup](README.md#save-your-fileferry-upload-token). Paste it only in the Jenkins **Secret** field over HTTPS or a trusted local connection. Keep the credential ID in the job and leave the token itself in Jenkins Credentials.
- Use a dedicated account with limited credits and folder-scoped Secret text credentials. Anyone who controls a job or its Jenkinsfile may be able to use credentials available to it. Never give an untrusted pull request access.
- The controller looks up credentials in the build context. Connection tests and selectors require job configuration and item credential access. The test sends a real quota request.
- Use a trusted workspace, agent and encrypted remoting channel. Give the agent only the filesystem permissions it needs. Keep untrusted processes out of the workspace throughout each transfer. Path checks cannot isolate a workspace from a hostile process racing filesystem operations.
- The controller sends an API key over HTTPS to the gateway for quota and reservations. The agent receives the per-upload ticket. The account key and optional password are never passed as shell arguments by the plugin. Use a public HTTPS logo without secrets or signing parameters.
- Shareable download links can grant access to file contents. Jenkins may retain them in Pipeline step arguments, persisted variables, build metadata and notifications. Restrict job access and build retention. Freestyle environment export is opt-in and downstream tools can print it. Avoid debug HTTP logging, environment dumps and public console output.
- Use a separate password credential when protection is required. If a link is disclosed, remove the file from **Shared files** in the FileFerry app and confirm access has ended. If an upload token is exposed, contact the issuer about revocation. Updating a Jenkins credential does not revoke a previously issued token.
- The plugin sends no analytics. The GitHub workflow fetches public Jenkins security warnings during verification. It never requires a FileFerry account.
