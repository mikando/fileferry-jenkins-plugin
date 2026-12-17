// In FileFerry, open Settings > Upload token. Save the token in Jenkins as Secret text.
// Use only the credential ID below. Never paste the token into this file.
// Set <finalName>application</finalName> in the sample Maven build.
pipeline {
    agent { label 'linux' }
    stages {
        stage('Build') {
            steps {
                sh 'mvn -B clean package'
            }
        }
        stage('Share') {
            steps {
                script {
                    def share = fileFerryUpload(
                        credentialsId: 'fileferry-api-key',
                        filePath: 'target/application.jar',
                        expirationDays: 7
                    )
                    env.FILEFERRY_DOWNLOAD_URL = share.downloadUrl
                }
            }
        }
    }
}
