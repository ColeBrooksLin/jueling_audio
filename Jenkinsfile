pipeline {
    agent {
        kubernetes {
            podRetention never()
            yaml '''
apiVersion: v1
kind: Pod
metadata:
  labels:
    jenkins: build-agent
spec:
  dnsPolicy: None
  dnsConfig:
    nameservers:
    - "192.168.5.241"
  containers:
  - name: docker
    image: harbor.nbox.1852043.xyz:90/dockerhub/library/docker:24.0-cli
    command: ['cat']
    tty: true
    env:
    - name: DOCKER_HOST
      value: tcp://localhost:2375
  - name: dind
    image: harbor.nbox.1852043.xyz:90/dockerhub/library/docker:24.0-dind
    securityContext:
      privileged: true
    env:
    - name: DOCKER_TLS_CERTDIR
      value: ""
    args:
    - "--mtu=1400"
    - "--dns=192.168.5.241"
    - "--insecure-registry=harbor.nbox.1852043.xyz:90"
'''
        }
    }

    options {
        timeout(time: 30, unit: 'MINUTES')
        buildDiscarder(logRotator(numToKeepStr: '10'))
        timestamps()
    }

    environment {
        HARBOR_REGISTRY   = 'harbor.nbox.1852043.xyz:90'
        HARBOR_PROJECT    = 'jueling'
        IMAGE_NAME        = 'jueling-audio-webctl'
        HARBOR_CRED_ID    = 'harbor-cred'
        SONAR_HOST_URL    = 'https://sonarqube.nbox.1852043.xyz:90'
        SONAR_PROJECT_KEY = 'jueling_audio'
        SONAR_CRED_ID     = 'sonarqube'
        DOCKER_BUILDKIT   = '1'
    }

    stages {
        stage('1. Checkout') {
            steps {
                checkout scm
            }
        }

        stage('1.5 SonarQube Code Analysis') {
            steps {
                echo "====== 正在上报代码质量分析至 SonarQube (非阻塞旁路) ======"
                container('docker') {
                    withCredentials([usernamePassword(credentialsId: "${SONAR_CRED_ID}", usernameVariable: 'SONAR_USER', passwordVariable: 'SONAR_TOKEN')]) {
                        sh '''
                            until docker info >/dev/null 2>&1; do
                                echo "等待 DinD 守护进程启动..."
                                sleep 1
                            done

                            docker run --rm \
                                -v "${WORKSPACE}":/usr/src \
                                -w /usr/src \
                                ${HARBOR_REGISTRY}/dockerhub/sonarsource/sonar-scanner-cli:latest \
                                -Dsonar.host.url="${SONAR_HOST_URL}" \
                                -Dsonar.token="${SONAR_TOKEN}" \
                                -Dsonar.projectKey="${SONAR_PROJECT_KEY}" \
                                -Dsonar.projectName="${SONAR_PROJECT_KEY}" \
                                -Dsonar.sources=. \
                                -Dsonar.exclusions="**/target/**,**/build/**,**/.gradle/**,**/node_modules/**,**/*.apk" \
                                -Dsonar.qualitygate.wait=false || true
                        '''
                    }
                }
            }
        }

        stage('2. Prepare Version Tag') {
            steps {
                script {
                    def gitCommitShort = sh(script: "git rev-parse --short HEAD", returnStdout: true).trim()
                    def buildDate = sh(script: "date +%Y%m%d-%H%M", returnStdout: true).trim()
                    def tagsAtHead = sh(script: "git tag --points-at HEAD --sort=-version:refname 2>/dev/null || true", returnStdout: true).trim()
                    def firstTag = tagsAtHead ? tagsAtHead.split('\n')[0].trim() : ''

                    if (env.TAG_NAME) {
                        env.IMAGE_TAG = env.TAG_NAME
                    } else if (firstTag) {
                        env.IMAGE_TAG = firstTag
                    } else {
                        env.IMAGE_TAG = "${buildDate}-${gitCommitShort}-b${env.BUILD_NUMBER}"
                    }
                    echo "目标镜像标签: ${env.IMAGE_TAG} (同时推送 latest)"
                }
            }
        }

        stage('3. Build & Push to Harbor') {
            steps {
                container('docker') {
                    withCredentials([usernamePassword(credentialsId: "${HARBOR_CRED_ID}", usernameVariable: 'HARBOR_USER', passwordVariable: 'HARBOR_PASS')]) {
                        sh '''
                            until docker info >/dev/null 2>&1; do
                                echo "等待 DinD 守护进程启动..."
                                sleep 1
                            done

                            echo "${HARBOR_PASS}" | docker login "${HARBOR_REGISTRY}" -u "${HARBOR_USER}" --password-stdin

                            IMG="${HARBOR_REGISTRY}/${HARBOR_PROJECT}/${IMAGE_NAME}"
                            docker build -f server/Dockerfile \
                                --build-arg BASE_REGISTRY="${HARBOR_REGISTRY}/dockerhub/library" \
                                --build-arg CARGO_MIRROR_REGISTRY="sparse+https://nexus.nbox.1852043.xyz:90/repository/cargo-proxy/" \
                                -t "${IMG}:${IMAGE_TAG}" -t "${IMG}:latest" .

                            docker push "${IMG}:${IMAGE_TAG}"
                            docker push "${IMG}:latest"
                        '''
                    }
                }
            }
        }
    }

    post {
        success {
            echo "🎉 构建并推送 Harbor 成功: ${HARBOR_REGISTRY}/${HARBOR_PROJECT}/${IMAGE_NAME}:${IMAGE_TAG}"
            container('docker') {
                sh 'docker image prune -f 2>/dev/null || true'
            }
        }
        failure {
            echo "❌ 流水线失败，请检查日志。"
        }
    }
}
