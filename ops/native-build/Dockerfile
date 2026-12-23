# Where build.sh builds Qwixx's native image: Linux on ARM64, like the Pi, with GraalVM's
# native-image and Maven. On an Apple Silicon Mac, Docker runs it at full speed.
# GraalVM as BellSoft's Liberica Native Image Kit rather than Oracle's build of it: the one Spring
# Boot's own native builds use.
FROM bellsoft/liberica-native-image-kit-container:jdk-25-nik-25-glibc

# The Maven the laptop uses; the build needs 3.9 or newer. The image has wget, not curl.
ARG MAVEN_VERSION=3.10.3
RUN wget -qO- "https://archive.apache.org/dist/maven/maven-3/${MAVEN_VERSION}/binaries/apache-maven-${MAVEN_VERSION}-bin.tar.gz" \
      | tar -xz -C /opt \
 && ln -s "/opt/apache-maven-${MAVEN_VERSION}/bin/mvn" /usr/local/bin/mvn