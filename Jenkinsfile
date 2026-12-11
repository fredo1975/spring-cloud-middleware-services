pipeline {
    agent any

    tools {
        maven 'Maven 3.9.12'
        jdk 'jdk25'
    }

    environment {
        DEV_SERVERS = '192.168.1.105,192.168.1.133'
        PROD_SERVERS = '192.168.1.108,192.168.1.106'

        ARTIFACTORY_BASE_URL = 'http://192.168.1.133:8082/artifactory'
        ARTIFACTORY_RESOLVE_REPO = 'maven-virtual'
        ARTIFACTORY_SNAPSHOT_REPO = 'maven-local'
        ARTIFACTORY_RELEASE_REPO = 'maven-local'
        COMMONS_GROUP_ID = 'fr.bluechipit.dvdtheque.commons'

        JAVA_OPTS = '-Djava.io.tmpdir=/var/tmp/exportDir'
        ENV = "${params.env_deploy}"
    }

    stages {
        stage('Initialize') {
            steps {
                script {
                    gitCheckout(ENV)
                    env.GIT_COMMIT_SHORT = sh(script: "git rev-parse --short HEAD", returnStdout: true).trim()
                    env.VERSION = getArtifactVersion(ENV)
                }

                echo "Preparing ${params.project} for ${ENV} version ${env.VERSION}"
                sh """
                    echo "VERSION = ${env.VERSION}"
                    echo "PROJECT = ${params.project}"
                    echo "ENV = ${ENV}"
                """
                sh 'java -version'
                sh 'javac -version'
                sh 'mvn -v'
            }
        }

        stage('Build and Deploy') {
            steps {
                script {
                    if (params.project in ['commons', 'dvdtheque-commons']) {
                        buildAndDeployCommons(ENV, env.VERSION)
                        return
                    }

                    def serviceMap = [
                        'service-config':     [dir: 'config-service',           service: 'dvdtheque-server-config',      needsCommons: false],
                        'eureka':             [dir: 'discovery-service',        service: 'dvdtheque-discovery-server',   needsCommons: false],
                        'api-gateway':        [dir: 'api-gateway-service',      service: 'dvdtheque-api-gateway-server', needsCommons: false],
                        'dvdtheque-rest':     [dir: 'dvdtheque-service',        service: 'dvdtheque-rest',                 needsCommons: true],
                        'dvdtheque-tmdb':     [dir: 'dvdtheque-tmdb-service',   service: 'dvdtheque-tmdb',                 needsCommons: true],
                        'dvdtheque-batch':    [dir: 'dvdtheque-batch-service',  service: 'dvdtheque-batch',                needsCommons: true],
                        'dvdtheque-allocine': [dir: 'dvdtheque-allocine-service', service: 'dvdtheque-allocine',          needsCommons: true]
                    ]

                    def config = serviceMap[params.project]
                    if (!config) {
                        error "Unknown project: ${params.project}"
                    }

                    dir(config.dir) {
                        def jarPath = buildAndDeployService(ENV, env.VERSION, config.dir, config.service, config.needsCommons)
                        def targetIp = null
                        if (params.project == 'dvdtheque-batch' || params.project == 'dvdtheque-allocine') {
                            targetIp = (ENV == 'prod') ? '192.168.1.108' : null
                        }

                        deployToServers(
                            envName: ENV,
                            version: env.VERSION,
                            projectDir: config.dir,
                            serviceName: config.service,
                            jarPath: jarPath,
                            specificIp: targetIp
                        )
                    }
                }
            }
        }
    }

    post {
        always {
            cleanWs()
        }
    }
}

private void deployToServers(Map args) {
    String envName     = args.envName
    String version     = args.version
    String projectDir  = args.projectDir
    String serviceName = args.serviceName
    String jarPath     = args.jarPath
    String specificIp  = args.specificIp

    if (!jarPath) {
        error "jarPath is null or empty for ${serviceName} (version ${version})"
    }

    def targetList = specificIp
        ? [specificIp]
        : ((envName == 'prod') ? PROD_SERVERS.split(',') : DEV_SERVERS.split(','))

    targetList.each { ip ->
        def cleanIp = ip.trim()
        echo "Deploying ${serviceName} version ${version} (${jarPath}) on ${cleanIp}"

        def folderName = "${serviceName}_service".replace('-', '_')
        def folderPath = "/opt/${folderName}"
        def versionedJarName = "${projectDir}-${version}.jar"
        def remoteReleasesDir = "${folderPath}/releases"
        def remoteVersionedJar = "${remoteReleasesDir}/${versionedJarName}"
        def remoteActiveLink = "${folderPath}/${projectDir}.jar"
        def remoteTmpJar = "/tmp/${versionedJarName}"

        sh """
            set -euo pipefail
            scp -o StrictHostKeyChecking=yes "${jarPath}" "jenkins@${cleanIp}:${remoteTmpJar}"

            ssh -o StrictHostKeyChecking=yes "jenkins@${cleanIp}" '
                set -euo pipefail
                sudo mkdir -p "${remoteReleasesDir}" "${folderPath}/logs"
                sudo cp "${remoteTmpJar}" "${remoteVersionedJar}"
                rm -f "${remoteTmpJar}"
                sudo chown -R dvdtheque-user:java-app-gr "${folderPath}"

                sudo systemctl stop "${serviceName}.service"
                sudo ln -sfn "${remoteVersionedJar}" "${remoteActiveLink}"
                sudo chown -h dvdtheque-user:java-app-gr "${remoteActiveLink}"
                sudo systemctl start "${serviceName}.service"

                sudo ls -1t "${remoteReleasesDir}/${projectDir}-"*.jar 2>/dev/null | tail -n +6 | sudo xargs -r rm -f

                systemctl is-active "${serviceName}.service" || (sudo journalctl -u "${serviceName}.service" -n 30 && exit 1)
            '
        """
    }
}

private void gitCheckout(String envName) {
    sh "echo Checking out branch for ${envName}..."

    if (envName == 'dev') {
        sh """
            git fetch --prune origin
            git checkout --force develop
            git reset --hard origin/develop
            git clean -fdq
        """
    } else if (envName == 'prod') {
        sh """
            git fetch --prune origin
            git checkout --force main
            git reset --hard origin/main
            git clean -fdq
        """
    } else {
        error "Unsupported target environment: ${envName}"
    }
}

private String readPomVersion() {
    def pomVersion = ''
    dir('dvdtheque-commons') {
        pomVersion = sh(
            script: "mvn -B -q -DforceStdout help:evaluate -Dexpression=project.version",
            returnStdout: true
        ).trim()
    }

    if (!pomVersion || pomVersion == 'null') {
        error "Unable to read project.version from dvdtheque-commons/pom.xml"
    }
    return pomVersion
}

private String getArtifactVersion(String envName) {
    def rawVersion = readPomVersion()
    def baseVersion = rawVersion.replaceAll(/-SNAPSHOT$/, '')

    if (envName == 'dev') {
        return "${baseVersion}-SNAPSHOT"
    }
    if (envName == 'prod') {
        return baseVersion
    }
    error "Cannot determine artifact version for environment: ${envName}"
}

private void prepareTmpExportDir() {
    sh """
        mkdir -p /var/tmp/exportDir
        chmod 775 /var/tmp/exportDir
        test -d /var/tmp/exportDir && test -w /var/tmp/exportDir
    """
}

private void buildAndDeployCommons(String envName, String version) {
    def deployRepoId = (envName == 'dev') ? 'artifactory-snapshots' : 'artifactory-releases'
    def deployRepoKey = (envName == 'dev') ? ARTIFACTORY_SNAPSHOT_REPO : ARTIFACTORY_RELEASE_REPO
    def deployUrl = "${ARTIFACTORY_BASE_URL}/${deployRepoKey}"

    dir('dvdtheque-commons') {
        configFileProvider([
            configFile(fileId: 'artifactory-maven-settings', variable: 'SETTINGS_XML')
        ]) {
            sh """
                set -e
                mvn -B -s "\${SETTINGS_XML}" org.codehaus.mojo:versions-maven-plugin:2.8.1:set \
                    -DnewVersion=${version} \
                    -DgenerateBackupPoms=false
            """

            prepareTmpExportDir()
            sh """
                set -e
                mvn -B -s "\${SETTINGS_XML}" clean deploy \
                    -DaltDeploymentRepository=${deployRepoId}::default::${deployUrl} \
                    -DargLine="${JAVA_OPTS}"
            """
        }

        sh "test -f target/dvdtheque-commons-${version}.jar"
    }
}

private String buildAndDeployService(String envName, String version, String projectDir, String serviceName, boolean needsCommons) {
    def jarFile = "target/${projectDir}-${version}.jar"
    def deployRepoId = (envName == 'dev') ? 'artifactory-snapshots' : 'artifactory-releases'
    def deployRepoKey = (envName == 'dev') ? ARTIFACTORY_SNAPSHOT_REPO : ARTIFACTORY_RELEASE_REPO
    def deployUrl = "${ARTIFACTORY_BASE_URL}/${deployRepoKey}"

    echo "Building and deploying ${serviceName} (${jarFile}) for ${envName}"

    configFileProvider([
        configFile(fileId: 'artifactory-maven-settings', variable: 'SETTINGS_XML')
    ]) {
        sh """
            set -e
            mvn -B -s "\${SETTINGS_XML}" org.codehaus.mojo:versions-maven-plugin:2.8.1:set \
                -DnewVersion=${version} \
                -DgenerateBackupPoms=false
        """

        if (needsCommons) {
            sh """
                set -e
                mvn -B -s "\${SETTINGS_XML}" org.codehaus.mojo:versions-maven-plugin:2.8.1:use-dep-version \
                    -Dincludes=${COMMONS_GROUP_ID}:dvdtheque-commons \
                    -DdepVersion=${version} \
                    -DallowSnapshots=true \
                    -DgenerateBackupPoms=false
            """
        }

        prepareTmpExportDir()
        sh """
            set -e
            mvn -B -s "\${SETTINGS_XML}" clean deploy \
                -DaltDeploymentRepository=${deployRepoId}::default::${deployUrl} \
                -DargLine="${JAVA_OPTS}"
        """
    }

    sh "test -f ${jarFile}"
    return jarFile
}