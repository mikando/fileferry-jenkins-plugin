// In FileFerry, open Settings > Upload token. Save the token in Jenkins as Secret text.
// Use only the credential ID below. Never paste the token into this file.
properties([disableConcurrentBuilds(), parameters([
    booleanParam(name: 'SHARE', defaultValue: false,
        description: 'Use the fileferry-api-key Secret text credential to share the report for one day. Anyone who can read the build log can use the link.')
])])

node {
    try {
        stage('Build demo') {
            deleteDir()
            writeFile file: 'Report.java', text: '''
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;

public class Report {
    public static void main(String[] args) throws Exception {
        int[] dailyOrders = {24, 32, 28, 40, 51, 34, 47};
        int total = java.util.Arrays.stream(dailyOrders).sum();
        if (total != 256) throw new IllegalStateException("Unexpected total");
        String report = "Weekly order report | " + LocalDate.now() + "\\n"
            + "Demo data generated in Jenkins\\n\\n"
            + "Day       Orders\\n";
        String[] days = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
        for (int i = 0; i < days.length; i++) {
            report += String.format("%-9s %2d  %s%n", days[i], dailyOrders[i], "|".repeat(dailyOrders[i] / 2));
        }
        Files.writeString(Path.of("weekly-report.txt"), report + "\\nTotal     " + total + "\\n");
    }
}
'''
            sh 'javac Report.java && java Report'
        }

        stage('Check report') {
            sh 'test -s weekly-report.txt && grep -q "^Total     256$" weekly-report.txt'
            archiveArtifacts artifacts: 'weekly-report.txt', fingerprint: true
        }

        if (params.SHARE) {
            def account = 'fileferry-api-key'
            stage('Check FileFerry credits') {
                def q = fileFerryGetCredits credentialsId: account
                def bytes = sh(script: 'wc -c < weekly-report.txt', returnStdout: true).trim().toLong()
                if (q.remainingStorageByteDays < bytes || q.remainingBandwidthBytes < bytes) {
                    error 'Insufficient FileFerry credits to store the report for one day and allow one download.'
                }
            }
            stage('Share with FileFerry') {
                def result = fileFerryUpload credentialsId: account,
                    filePath: 'weekly-report.txt', expirationDays: 1, directDownload: true
                if (!result.downloadUrl) error 'Missing download link.'
                currentBuild.description = 'FileFerry shared · 1 day'
                echo 'Upload verified. The link expires in one day.'
                echo "FileFerry download URL: ${result.downloadUrl}"
            }
        } else {
            echo 'Local build only. Set SHARE for a one-day FileFerry upload.'
            currentBuild.description = 'Local build only'
        }
    } finally {
        deleteDir()
    }
}
