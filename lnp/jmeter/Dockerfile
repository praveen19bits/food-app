FROM eclipse-temurin:21-jre
ARG JMETER_VERSION=5.6.3
RUN set -eu; \
    cd /tmp; \
    url="https://archive.apache.org/dist/jmeter/binaries/apache-jmeter-${JMETER_VERSION}.tgz"; \
    curl -fsSL -O "$url"; \
    curl -fsSL -O "$url.sha512"; \
    sha512sum -c "apache-jmeter-${JMETER_VERSION}.tgz.sha512"; \
    mkdir /opt/jmeter; \
    tar -xzf "apache-jmeter-${JMETER_VERSION}.tgz" -C /opt/jmeter --strip-components=1; \
    rm apache-jmeter-*
WORKDIR /results
ENTRYPOINT ["/opt/jmeter/bin/jmeter"]
