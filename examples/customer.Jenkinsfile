// In FileFerry, open Settings > Upload token. Save the token in Jenkins as Secret text.
// Use only the credential ID below. Never paste the token into this file.
// This example requires the Jenkins Mailer plugin and a configured SMTP server.
// Replace the address with an authorized recipient. Use a dedicated trusted job.
pipeline {
    agent { label 'linux' }
    stages {
        stage('Package') {
            steps {
                sh 'zip -r release.zip dist/'
            }
        }
        stage('Share') {
            steps {
                script {
                    def share = fileFerryUpload(
                        credentialsId: 'fileferry-api-key',
                        filePath: 'release.zip',
                        passwordCredentialsId: 'customer-download-password',
                        directDownload: false,
                        expirationDays: 3
                    )
                    env.FILEFERRY_DOWNLOAD_URL = share.downloadUrl
                }
            }
        }
        stage('Notify customer') {
            steps {
                mail to: 'customer@example.org',
                    subject: 'Your build is ready',
                    body: "Download within three days.\n${env.FILEFERRY_DOWNLOAD_URL}\nUse the password provided separately."
            }
        }
    }
}
