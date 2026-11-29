FROM jenkins/jenkins:2.580.3-jdk21
RUN jenkins-plugin-cli --plugins configuration-as-code job-dsl workflow-aggregator git credentials-binding
