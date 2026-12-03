# The image of the demo for the container stack of Heroku. The build context is the installed distribution of the demo:
#   ./gradlew :server-demo:installDist
#   docker build --file modules/server/demo/Dockerfile modules/server/demo/build/install/rego4k-demo
# `just demo-image` and the workflow `demo` do these steps. The image holds only a JRE and the distribution, so the
# jars in the image are the jars that the tests of the build used.
FROM eclipse-temurin:21-jre

COPY . /app

# A basic dyno has 512 MB. The heap gets 300 MB. The rest is for the metaspace, the code cache and the threads. The
# serial collector uses the least memory. Change these options on Heroku with `heroku config:set JAVA_OPTS=...`.
ENV JAVA_OPTS="-Xmx300m -Xss512k -XX:MaxMetaspaceSize=128m -XX:+UseSerialGC -XX:CICompilerCount=2"
# The demo reads its bundles, its key, its styles and its images from the copy in the distribution.
ENV REGO4K_DEMO_OPTS="-Drego4k.demo.files=/app/files"

# Heroku sets the environment variable PORT. Without it, the demo uses the port 8181.
EXPOSE 8181
CMD ["/app/bin/rego4k-demo"]
