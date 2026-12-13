pipeline {
    agent any

    parameters {
        choice(name: 'env_deploy', choices: ['dev', 'prod'], description: 'Environnement cible')
        choice(name: 'project', choices: [
            'commons',
            'dvdtheque-commons',
            'service-config',
            'eureka',
            'api-gateway',
            'dvdtheque-rest',
            'dvdtheque-tmdb',
            'dvdtheque-batch',
            'dvdtheque-allocine'
        ], description: 'Projet ou microservice à builder et déployer')
        choice(name: 'bump_main_on_prod', choices: ['patch', 'minor', 'none'], description: 'Incrémenter la version SNAPSHOT du projet sélectionné sur main après un déploiement prod')
    }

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

        GIT_CREDENTIALS_ID = 'github-pat-credentials'
        JAVA_OPTS = '-Djava.io.tmpdir=/var/tmp/exportDir'
        ENV = "${params.env_deploy}"
    }

    stages {
        stage('Initialize') {
            steps {
                script {
                    checkoutMain()
                    def selectedDir = resolveProjectDir(params.project)
                    env.GIT_COMMIT_SHORT = sh(script: "git rev-parse --short HEAD", returnStdout: true).trim()
                    env.RAW_POM_VERSION = readPomVersion(selectedDir)
                    env.VERSION = getArtifactVersion(ENV, env.RAW_POM_VERSION)
                }

                echo "Trunk-based (main) | ${params.project} -> ${ENV} (POM: ${env.RAW_POM_VERSION} | Artifact: ${env.VERSION})"
                sh """
                    echo "RAW_POM_VERSION = ${env.RAW_POM_VERSION}"
                    echo "VERSION         = ${env.VERSION}"
                    echo "PROJECT         = ${params.project}"
                    echo "ENV             = ${ENV}"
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

        stage('Release Tag & Bump Main') {
            when {
                expression { env.ENV == 'prod' }
            }
            steps {
                script {
                    tagReleaseOnMain(env.VERSION, params.project, env.GIT_CREDENTIALS_ID)

                    if (params.bump_main_on_prod != 'none') {
                        def selectedDir = resolveProjectDir(params.project)
                        def nextSnapshot = bumpNextSnapshotVersion(env.RAW_POM_VERSION, params.bump_main_on_prod)
                        echo "Bumping ${selectedDir}/pom.xml from ${env.RAW_POM_VERSION} to ${nextSnapshot} (${params.bump_main_on_prod})"
                        updateAndPushMainVersion(selectedDir, nextSnapshot, env.GIT_CREDENTIALS_ID)
                    } else {
                        echo "bump_main_on_prod=none : main version unchanged."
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

private String resolveProjectDir(String projectName) {
    if (projectName in ['commons', 'dvdtheque-commons']) {
        return 'dvdtheque-commons'
    }

    def serviceDirs = [
        'service-config':     'config-service',
        'eureka':             'discovery-service',
        'api-gateway':        'api-gateway-service',
        'dvdtheque-rest':     'dvdtheque-service',
        'dvdtheque-tmdb':     'dvdtheque-tmdb-service',
        'dvdtheque-batch':    'dvdtheque-batch-service',
        'dvdtheque-allocine': 'dvdtheque-allocine-service'
    ]

    def projectDir = serviceDirs[projectName]
    if (!projectDir) {
        error "Unknown project: ${projectName}"
    }
    return projectDir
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
        """

        sh """
            set -euo pipefail
            ssh -o StrictHostKeyChecking=yes "jenkins@${cleanIp}" \
                "REMOTE_RELEASES_DIR='${remoteReleasesDir}' \
                 FOLDER_PATH='${folderPath}' \
                 REMOTE_VERSIONED_JAR='${remoteVersionedJar}' \
                 REMOTE_ACTIVE_LINK='${remoteActiveLink}' \
                 REMOTE_TMP_JAR='${remoteTmpJar}' \
                 VERSIONED_JAR_NAME='${versionedJarName}' \
                 PROJECT_DIR='${projectDir}' \
                 SERVICE_NAME='${serviceName}' \
                 bash -s" << 'EOF'
set -euo pipefail

sudo mkdir -p "\$REMOTE_RELEASES_DIR" "\$FOLDER_PATH/logs"

PREV_JAR=""
if [ -L "\$REMOTE_ACTIVE_LINK" ]; then
    RESOLVED_PREV="\$(readlink -f "\$REMOTE_ACTIVE_LINK" || true)"
    if [ -n "\$RESOLVED_PREV" ] && [ -f "\$RESOLVED_PREV" ] && [ "\$RESOLVED_PREV" != "\$REMOTE_VERSIONED_JAR" ]; then
        PREV_JAR="\$RESOLVED_PREV"
    fi
fi

sudo cp "\$REMOTE_TMP_JAR" "\$REMOTE_VERSIONED_JAR"
rm -f "\$REMOTE_TMP_JAR"
sudo chown -R dvdtheque-user:java-app-gr "\$FOLDER_PATH"

sudo systemctl stop "\$SERVICE_NAME.service"
sudo ln -sfn "\$REMOTE_VERSIONED_JAR" "\$REMOTE_ACTIVE_LINK"
sudo chown -h dvdtheque-user:java-app-gr "\$REMOTE_ACTIVE_LINK"

set +e
sudo systemctl start "\$SERVICE_NAME.service"
START_RC=\$?
sleep 3
systemctl is-active --quiet "\$SERVICE_NAME.service"
ACTIVE_RC=\$?
set -e

if [ "\$START_RC" -ne 0 ] || [ "\$ACTIVE_RC" -ne 0 ]; then
    echo "ERROR: \$SERVICE_NAME.service failed to start with \$VERSIONED_JAR_NAME on \$(hostname)" >&2
    sudo journalctl -u "\$SERVICE_NAME.service" -n 40 --no-pager >&2 || true

    if [ -n "\$PREV_JAR" ]; then
        echo "Rolling back \$SERVICE_NAME.service to \$PREV_JAR..." >&2
        sudo ln -sfn "\$PREV_JAR" "\$REMOTE_ACTIVE_LINK"
        sudo chown -h dvdtheque-user:java-app-gr "\$REMOTE_ACTIVE_LINK"
        if sudo systemctl start "\$SERVICE_NAME.service" && sleep 3 && systemctl is-active --quiet "\$SERVICE_NAME.service"; then
            echo "Rollback succeeded: active JAR is now \$(readlink -f "\$REMOTE_ACTIVE_LINK")" >&2
        else
            echo "CRITICAL: Rollback also failed for \$SERVICE_NAME.service" >&2
            sudo journalctl -u "\$SERVICE_NAME.service" -n 40 --no-pager >&2 || true
        fi
    else
        echo "No previous valid JAR found for rollback." >&2
    fi
    exit 1
fi

sudo ls -1t "\$REMOTE_RELEASES_DIR/\$PROJECT_DIR-"*.jar 2>/dev/null | tail -n +6 | sudo xargs -r rm -f
echo "Deployed \$VERSIONED_JAR_NAME successfully (\$(readlink -f "\$REMOTE_ACTIVE_LINK"))"
EOF
        """
    }
}

private void checkoutMain() {
    sh """
        set -euo pipefail
        git fetch --prune origin
        git checkout --force main
        git reset --hard origin/main
        git clean -fdq
    """
}

private String readPomVersion(String projectDir) {
    def pomVersion = ''
    dir(projectDir) {
        pomVersion = sh(
            script: "mvn -B -q -DforceStdout help:evaluate -Dexpression=project.version",
            returnStdout: true
        ).trim()
    }

    if (!pomVersion || pomVersion == 'null') {
        error "Unable to read project.version from ${projectDir}/pom.xml"
    }
    return pomVersion
}

private String getArtifactVersion(String envName, String rawPomVersion) {
    def baseVersion = rawPomVersion.replaceAll(/-SNAPSHOT$/, '')

    if (envName == 'dev') {
        return "${baseVersion}-SNAPSHOT"
    }
    if (envName == 'prod') {
        return baseVersion
    }
    error "Cannot determine artifact version for environment: ${envName}"
}

private String bumpNextSnapshotVersion(String currentPomVersion, String bumpType) {
    def cleanVersion = currentPomVersion.replaceAll(/-SNAPSHOT$/, '')
    def parts = cleanVersion.tokenize('.')
    if (parts.size() < 3) {
        error "Version format not supported for auto-bump: ${currentPomVersion}"
    }

    int major = parts[0].toInteger()
    int minor = parts[1].toInteger()
    int patch = parts[2].toInteger()

    if (bumpType == 'minor') {
        minor += 1
        patch = 0
    } else if (bumpType == 'patch') {
        patch += 1
    } else {
        error "Unsupported bumpType: ${bumpType}"
    }

    return "${major}.${minor}.${patch}-SNAPSHOT"
}

private void tagReleaseOnMain(String releaseVersion, String projectName, String gitCredentialsId) {
    def tagName = "v${releaseVersion}-${projectName}"

    withCredentials([usernamePassword(credentialsId: gitCredentialsId, usernameVariable: 'GIT_USER', passwordVariable: 'GIT_TOKEN')]) {
        sh """
            set -euo pipefail
            git config user.name "Jenkins CI"
            git config user.email "jenkins@bluechipit.local"

            if git rev-parse -q --verify "refs/tags/${tagName}" >/dev/null; then
                echo "Tag ${tagName} already exists locally, skipping tag creation."
            else
                git tag -a "${tagName}" -m "Release ${releaseVersion} (${projectName}) deployed to prod"
            fi

            ORIG_URL="\$(git remote get-url origin)"
            AUTH_URL="\$(echo "\$ORIG_URL" | sed -E "s#https://#https://\${GIT_USER}:\${GIT_TOKEN}@#")"
            git remote set-url origin "\$AUTH_URL"
            trap 'git remote set-url origin "\$ORIG_URL"' EXIT

            git push origin "${tagName}"
            echo "Pushed release tag ${tagName}"
        """
    }
}

private void updateAndPushMainVersion(String projectDir, String nextSnapshotVersion, String gitCredentialsId) {
    configFileProvider([
        configFile(fileId: 'artifactory-maven-settings', variable: 'SETTINGS_XML')
    ]) {
        withCredentials([usernamePassword(credentialsId: gitCredentialsId, usernameVariable: 'GIT_USER', passwordVariable: 'GIT_TOKEN')]) {
            sh """
                set -euo pipefail
                ORIG_URL="\$(git remote get-url origin)"
                AUTH_URL="\$(echo "\$ORIG_URL" | sed -E "s#https://#https://\${GIT_USER}:\${GIT_TOKEN}@#")"
                git remote set-url origin "\$AUTH_URL"
                trap 'git remote set-url origin "\$ORIG_URL"' EXIT

                git fetch --prune origin
                git checkout --force main
                git reset --hard origin/main
                git clean -fdq

                test -f "${projectDir}/pom.xml"
                (
                    cd "${projectDir}"
                    mvn -B -s "\${SETTINGS_XML}" org.codehaus.mojo:versions-maven-plugin:2.8.1:set \
                        -DnewVersion=${nextSnapshotVersion} \
                        -DgenerateBackupPoms=false
                )

                test -z "\$(find . -name '*.versionsBackup')"
                git status --short

                ACTUAL_VER=\$(cd "${projectDir}" && mvn -B -q -DforceStdout help:evaluate -Dexpression=project.version)
                echo "Verified ${projectDir}/pom.xml version on main: \${ACTUAL_VER}"
                test "\${ACTUAL_VER}" = "${nextSnapshotVersion}"

                git config user.name "Jenkins CI"
                git config user.email "jenkins@bluechipit.local"
                git add "${projectDir}/pom.xml"
                git diff --cached --quiet || git commit -m "chore(release): bump ${projectDir} version to ${nextSnapshotVersion} [skip ci]"
                git push origin HEAD:main
                git ls-remote --heads origin main
            """
        }
    }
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