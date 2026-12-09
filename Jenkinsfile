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
        ARTIFACTORY_USER = 'admin'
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
                    env.VERSION = getArtifactVersion(ENV, env.GIT_COMMIT_SHORT)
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
                        buildCommonsLibrary(ENV, env.VERSION)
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
                        def jarPath = buildService(ENV, env.VERSION, config.dir, config.service, config.needsCommons)
                        def targetIp = null
                        if (params.project == 'dvdtheque-batch' || params.project == 'dvdtheque-allocine') {
                            targetIp = (ENV == 'prod') ? '192.168.1.108' : null
                        }
                        deployToServers(ENV, config.dir, config.service, jarPath, targetIp)
                    }
                }
            }
        }
    }
}

private void deployToServers(String envName, String projectDir, String serviceName, String jarPath, String specificIp = null) {
    def targetList = specificIp
        ? [specificIp]
        : ((envName == 'prod') ? PROD_SERVERS.split(',') : DEV_SERVERS.split(','))

    targetList.each { ip ->
        def cleanIp = ip.trim()
        echo "Processing ${serviceName} on ${cleanIp}"

        def folderName = "${serviceName}_service".replace('-', '_')
        def folderPath = "/opt/${folderName}"

        sh "ssh jenkins@${cleanIp} 'sudo mkdir -p ${folderPath}/logs && sudo chown -R dvdtheque-user:java-app-gr ${folderPath}/logs'"
        sh "ssh jenkins@${cleanIp} sudo systemctl stop ${serviceName}.service"
        sh "scp ${jarPath} jenkins@${cleanIp}:${folderPath}/${projectDir}.jar"
        sh "ssh jenkins@${cleanIp} sudo systemctl start ${serviceName}.service"
        sh "ssh jenkins@${cleanIp} 'systemctl is-active ${serviceName}.service || (sudo journalctl -u ${serviceName}.service -n 20 && exit 1)'"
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

private String getArtifactVersion(String envName, String gitCommit) {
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

private void writeArtifactorySettings(String settingsPath, String resolveRepoId, String resolveUrl, String deployRepoId) {
    sh """
        set -e
        cat <<EOF > ${settingsPath}
<settings>
  <servers>
    <server>
      <id>${resolveRepoId}</id>
      <username>\${ARTIFACTORY_USER}</username>
      <password>\${ARTIFACTORY_PASS}</password>
    </server>
    <server>
      <id>${deployRepoId}</id>
      <username>\${ARTIFACTORY_USER}</username>
      <password>\${ARTIFACTORY_PASS}</password>
    </server>
  </servers>
  <mirrors>
    <mirror>
      <id>${resolveRepoId}</id>
      <name>Artifactory Virtual Mirror</name>
      <url>${resolveUrl}</url>
      <mirrorOf>*</mirrorOf>
    </mirror>
  </mirrors>
  <profiles>
    <profile>
      <id>artifactory-resolve</id>
      <repositories>
        <repository>
          <id>${resolveRepoId}</id>
          <url>${resolveUrl}</url>
          <releases><enabled>true</enabled></releases>
          <snapshots><enabled>true</enabled></snapshots>
        </repository>
      </repositories>
      <pluginRepositories>
        <pluginRepository>
          <id>${resolveRepoId}</id>
          <url>${resolveUrl}</url>
          <releases><enabled>true</enabled></releases>
          <snapshots><enabled>true</enabled></snapshots>
        </pluginRepository>
      </pluginRepositories>
    </profile>
  </profiles>
  <activeProfiles>
    <activeProfile>artifactory-resolve</activeProfile>
  </activeProfiles>
</settings>
EOF
    """
}

private void buildCommonsLibrary(String envName, String version) {
    dir('dvdtheque-commons') {
        def resolveRepoId = 'artifactory-virtual'
        def resolveUrl = "${ARTIFACTORY_BASE_URL}/${ARTIFACTORY_RESOLVE_REPO}"
        def deployRepoId = (envName == 'dev') ? 'artifactory-snapshots' : 'artifactory-releases'
        def settingsPath = 'artifactory-settings.xml'

        withCredentials([
            usernamePassword(
                credentialsId: 'artifactory-username-id',
                usernameVariable: 'ARTIFACTORY_USER',
                passwordVariable: 'ARTIFACTORY_PASS'
            )
        ]) {
            try {
                writeArtifactorySettings(settingsPath, resolveRepoId, resolveUrl, deployRepoId)

                sh """
                    set -e
                    mvn -B -s ${settingsPath} org.codehaus.mojo:versions-maven-plugin:2.8.1:set \
                        -DnewVersion=${version} \
                        -DgenerateBackupPoms=false
                """

                prepareTmpExportDir()
                sh """
                    set -e
                    mvn -B -s ${settingsPath} clean install -DargLine="${JAVA_OPTS}"
                """
            } finally {
                sh "rm -f ${settingsPath}"
            }
        }

        def jarFile = "target/dvdtheque-commons-${version}.jar"
        sh "test -f ${jarFile}"
        uploadJarToArtifactory(envName, version, 'dvdtheque-commons', jarFile)
    }
}

private String buildService(String envName, String version, String projectDir, String serviceName, boolean needsCommons) {
    def jarFile = "target/${projectDir}-${version}.jar"
    def resolveRepoId = 'artifactory-virtual'
    def resolveUrl = "${ARTIFACTORY_BASE_URL}/${ARTIFACTORY_RESOLVE_REPO}"
    def deployRepoId = (envName == 'dev') ? 'artifactory-snapshots' : 'artifactory-releases'
    def settingsPath = 'artifactory-settings.xml'

    echo "Building ${serviceName} (${jarFile}) for ${envName}"

    withCredentials([
        usernamePassword(
            credentialsId: 'artifactory-username-id',
            usernameVariable: 'ARTIFACTORY_USER',
            passwordVariable: 'ARTIFACTORY_PASS'
        )
    ]) {
        try {
            writeArtifactorySettings(settingsPath, resolveRepoId, resolveUrl, deployRepoId)

            sh """
                set -e
                mvn -B -s ${settingsPath} org.codehaus.mojo:versions-maven-plugin:2.8.1:set \
                    -DnewVersion=${version} \
                    -DgenerateBackupPoms=false
            """

            if (needsCommons) {
                sh """
                    set -e
                    mvn -B -s ${settingsPath} org.codehaus.mojo:versions-maven-plugin:2.8.1:use-dep-version \
                        -Dincludes=${COMMONS_GROUP_ID}:dvdtheque-commons \
                        -DdepVersion=${version} \
                        -DallowSnapshots=true \
                        -DgenerateBackupPoms=false
                """
            }

            prepareTmpExportDir()
            sh """
                set -e
                mvn -B -s ${settingsPath} clean install -DargLine="${JAVA_OPTS}"
            """
        } finally {
            sh "rm -f ${settingsPath}"
        }
    }

    sh "test -f ${jarFile}"
    uploadJarToArtifactory(envName, version, serviceName, jarFile)

    return jarFile
}

private void uploadJarToArtifactory(String envName, String version, String artifactId, String jarFile) {
    def repoKey = (envName == 'dev') ? ARTIFACTORY_SNAPSHOT_REPO : ARTIFACTORY_RELEASE_REPO
    def repoUrl = "${ARTIFACTORY_BASE_URL}/${repoKey}"
    def resolveRepoId = 'artifactory-virtual'
    def resolveUrl = "${ARTIFACTORY_BASE_URL}/${ARTIFACTORY_RESOLVE_REPO}"
    def deployRepoId = (envName == 'dev') ? 'artifactory-snapshots' : 'artifactory-releases'
    def settingsPath = 'artifactory-settings.xml'

    withCredentials([
        usernamePassword(
            credentialsId: 'artifactory-username-id',
            usernameVariable: 'ARTIFACTORY_USER',
            passwordVariable: 'ARTIFACTORY_PASS'
        )
    ]) {
        try {
            writeArtifactorySettings(settingsPath, resolveRepoId, resolveUrl, deployRepoId)

            sh """
                set -e
                if [ -f pom.xml ]; then
                    MODULE_GROUP_ID=\$(mvn -B -q -s ${settingsPath} -DforceStdout help:evaluate -Dexpression=project.groupId)
                    MODULE_ARTIFACT_ID=\$(mvn -B -q -s ${settingsPath} -DforceStdout help:evaluate -Dexpression=project.artifactId)
                    POM_ARG="-DpomFile=pom.xml"
                else
                    MODULE_GROUP_ID="${COMMONS_GROUP_ID}"
                    MODULE_ARTIFACT_ID="${artifactId}"
                    POM_ARG="-DgeneratePom=true"
                fi

                mvn -B -e -s ${settingsPath} org.apache.maven.plugins:maven-deploy-plugin:3.1.3:deploy-file \
                    -Dfile=${jarFile} \
                    \${POM_ARG} \
                    -DrepositoryId=${deployRepoId} \
                    -Durl=${repoUrl} \
                    -DgroupId=\${MODULE_GROUP_ID} \
                    -DartifactId=\${MODULE_ARTIFACT_ID} \
                    -Dversion=${version} \
                    -Dpackaging=jar
            """
        } finally {
            sh "rm -f ${settingsPath}"
        }
    }
}