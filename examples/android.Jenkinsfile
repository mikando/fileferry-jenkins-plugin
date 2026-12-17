// In FileFerry, open Settings > Upload token. Save the token in Jenkins as Secret text.
// Use only the credential ID below. Never paste the token into this file.
node('linux && android') {
    checkout scm
    stage('Build APK') {
        sh './gradlew clean assembleRelease'
    }
    stage('Share APKs') {
        def release = fileFerryUpload credentialsId: 'fileferry-api-key',
            filePath: 'app/build/outputs/apk/release/*.apk',
            directDownload: false, expirationDays: 2
        echo "Shared ${release.files.size()} APKs."
    }
}
