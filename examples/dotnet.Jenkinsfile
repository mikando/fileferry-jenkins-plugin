// In FileFerry, open Settings > Upload token. Save the token in Jenkins as Secret text.
// Use only the credential ID below. Never paste the token into this file.
// Windows agent with the .NET SDK and PowerShell.
node('windows') {
    checkout scm
    stage('Publish for Windows') {
        bat 'dotnet publish -c Release -o out'
        powershell 'Compress-Archive -Path out/* -DestinationPath application.zip -Force'
    }
    stage('Share ZIP') {
        def share = fileFerryUpload credentialsId: 'fileferry-api-key',
            filePath: 'application.zip', expirationDays: 3
        if (!share.downloadUrl) {
            error 'Missing download link.'
        }
    }
}
