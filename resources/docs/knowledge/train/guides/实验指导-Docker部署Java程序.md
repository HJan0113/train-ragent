# 实验指导：Docker 部署 Java 程序

## 一、实验目标

本实验要求学生将一个 Java Web 程序打包为可运行制品，并使用 Docker 构建镜像、启动容器、验证访问、查看日志和排查常见部署故障。实验重点不是记忆单条命令，而是掌握企业项目从代码到容器运行的标准流程。

完成实验后，学生应能够：

1. 理解 Java 程序容器化部署的基本过程。
2. 使用 Maven 或 Gradle 生成可运行的 JAR 包。
3. 编写适用于 Java 应用的 `Dockerfile`。
4. 使用 `docker build`、`docker run`、`docker logs`、`docker exec` 等命令完成部署与排查。
5. 通过端口映射、环境变量、日志挂载和健康检查完成基础运维配置。
6. 在实验报告中说明镜像、容器、端口、配置和日志之间的关系。

## 二、业务背景

学校实训平台需要部署一个“实验提交服务”。该服务用于接收学生提交记录、查询实验任务状态，并提供健康检查接口供平台判断服务是否可用。

本实验使用一个 Java Web 程序作为示例。程序可以是教师提供的 Spring Boot 项目，也可以是学生自建的简单 Java Web 项目。程序至少应提供一个健康检查接口：

```text
GET /health
```

接口返回示例：

```json
{
  "status": "UP",
  "service": "train-java-demo"
}
```

如果教师提供的是其他接口路径，应以教师给出的项目说明为准。

## 三、实验环境

- 操作系统：Ubuntu 22.04、CentOS Stream 或平台提供的 Linux 实训环境。
- Java 版本：JDK 17 或课程指定版本。
- 构建工具：Maven 3.8+ 或 Gradle 8+。
- 容器环境：Docker Engine 24+。
- 示例端口：应用内部端口 `8080`，宿主机访问端口 `18080`。
- 示例目录：`/home/student/train-docker-java`。

进入环境后，先执行以下检查：

```bash
java -version
mvn -version
docker version
docker compose version
pwd
whoami
df -h
free -h
```

如果 `docker version` 无法正常输出，应确认当前用户是否具备 Docker 使用权限，或联系教师、助教处理。

## 四、实验准备

### 1. 创建实验目录

```bash
mkdir -p /home/student/train-docker-java
cd /home/student/train-docker-java
```

目录建议只放本次实验相关文件，包括源代码、构建产物、`Dockerfile`、部署脚本和实验记录。

### 2. 获取 Java 项目

项目来源可以是 Git 仓库、平台上传文件或教师提供的压缩包。获取后确认目录结构：

```bash
ls -la
```

典型 Maven 项目结构如下：

```text
train-java-demo
├── pom.xml
├── src
│   └── main
│       ├── java
│       └── resources
└── README.md
```

如果项目根目录没有 `pom.xml` 或 `build.gradle`，应先确认是否进入了正确目录。

### 3. 本地构建 JAR 包

Maven 项目执行：

```bash
mvn clean package -DskipTests
```

构建成功后查看 `target` 目录：

```bash
ls -lh target
```

常见可运行 JAR 包名称示例：

```text
target/train-java-demo-1.0.0.jar
```

如果是 Gradle 项目，可执行：

```bash
./gradlew clean bootJar
ls -lh build/libs
```

## 五、编写 Dockerfile

在项目根目录创建 `Dockerfile`，内容如下：

```dockerfile
FROM eclipse-temurin:17-jre

WORKDIR /app

ARG JAR_FILE=target/*.jar
COPY ${JAR_FILE} app.jar

ENV JAVA_OPTS="-Xms256m -Xmx512m"
ENV APP_PROFILE="prod"

EXPOSE 8080

ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar /app/app.jar --spring.profiles.active=$APP_PROFILE"]
```

关键说明：

- `FROM` 指定基础镜像，Java 17 项目推荐使用 JRE 镜像运行。
- `WORKDIR` 指定容器内工作目录。
- `ARG JAR_FILE` 允许构建时传入 JAR 包路径。
- `COPY` 将构建产物复制进镜像。
- `ENV JAVA_OPTS` 设置 JVM 参数，便于控制内存。
- `EXPOSE 8080` 声明容器内应用端口。
- `ENTRYPOINT` 定义容器启动时执行的命令。

## 六、构建镜像

在项目根目录执行：

```bash
docker build -t train-java-demo:1.0.0 .
```

查看镜像：

```bash
docker images | grep train-java-demo
```

镜像命名建议包含业务名和版本号，例如：

```text
train-java-demo:1.0.0
```

不要长期使用没有版本含义的 `latest` 作为唯一标签，否则后续排查时难以判断实际部署的是哪个版本。

## 七、启动容器

### 1. 前台启动验证

首次启动建议先使用前台方式，便于直接观察日志：

```bash
docker run --rm \
  --name train-java-demo-test \
  -p 18080:8080 \
  -e APP_PROFILE=prod \
  train-java-demo:1.0.0
```

如果日志显示应用启动成功，再使用 `Ctrl + C` 停止测试容器。

### 2. 后台启动正式容器

```bash
docker run -d \
  --name train-java-demo \
  -p 18080:8080 \
  -e APP_PROFILE=prod \
  -e JAVA_OPTS="-Xms256m -Xmx512m" \
  -v /home/student/train-docker-java/logs:/app/logs \
  --restart unless-stopped \
  train-java-demo:1.0.0
```

参数说明：

| 参数 | 作用 |
| --- | --- |
| `-d` | 后台运行容器 |
| `--name` | 指定容器名称 |
| `-p 18080:8080` | 将宿主机 `18080` 端口映射到容器 `8080` 端口 |
| `-e` | 设置环境变量 |
| `-v` | 挂载日志目录，便于宿主机查看日志 |
| `--restart unless-stopped` | 容器异常退出后自动重启，手动停止后不再自动启动 |

## 八、验证部署结果

### 1. 查看容器状态

```bash
docker ps
```

应能看到 `train-java-demo` 容器处于 `Up` 状态。

### 2. 查看启动日志

```bash
docker logs --tail 100 train-java-demo
```

如果是 Spring Boot 程序，通常应看到类似信息：

```text
Started TrainJavaDemoApplication in 5.123 seconds
```

### 3. 访问健康检查接口

在服务器内部执行：

```bash
curl http://127.0.0.1:18080/health
```

如果平台提供外部访问地址，还应在浏览器访问：

```text
http://平台访问地址:18080/health
```

访问成功后保存截图，作为实验报告材料。

### 4. 进入容器检查文件

```bash
docker exec -it train-java-demo sh
pwd
ls -la /app
exit
```

该步骤用于理解容器内部文件系统与宿主机目录的区别。

## 九、使用 Docker Compose 部署

如果课程要求使用 Docker Compose，可在项目根目录创建 `compose.yaml`：

```yaml
services:
  train-java-demo:
    image: train-java-demo:1.0.0
    container_name: train-java-demo
    ports:
      - "18080:8080"
    environment:
      APP_PROFILE: prod
      JAVA_OPTS: "-Xms256m -Xmx512m"
    volumes:
      - ./logs:/app/logs
    restart: unless-stopped
    healthcheck:
      test: ["CMD-SHELL", "curl -f http://127.0.0.1:8080/health || exit 1"]
      interval: 30s
      timeout: 5s
      retries: 3
      start_period: 20s
```

启动服务：

```bash
docker compose up -d
```

查看服务：

```bash
docker compose ps
docker compose logs --tail 100 train-java-demo
```

停止服务：

```bash
docker compose down
```

如果基础镜像中没有 `curl`，健康检查可能失败。此时可以改用应用自身支持的健康检查方式，或在镜像中安装必要工具。生产环境中应优先选择轻量、稳定、可解释的健康检查方案。

## 十、配置管理要求

企业项目通常不把环境差异写死在代码中，而是通过环境变量、配置文件或配置中心控制。实验中至少应掌握以下配置方式：

### 1. 使用环境变量传入运行环境

```bash
docker run -d \
  --name train-java-demo \
  -p 18080:8080 \
  -e APP_PROFILE=test \
  train-java-demo:1.0.0
```

### 2. 使用 JVM 参数限制内存

```bash
docker run -d \
  --name train-java-demo \
  -p 18080:8080 \
  -e JAVA_OPTS="-Xms128m -Xmx256m" \
  train-java-demo:1.0.0
```

### 3. 使用挂载目录保存日志

```bash
mkdir -p /home/student/train-docker-java/logs
docker run -d \
  --name train-java-demo \
  -p 18080:8080 \
  -v /home/student/train-docker-java/logs:/app/logs \
  train-java-demo:1.0.0
```

日志目录挂载后，即使容器被删除，宿主机上的日志文件仍然可以保留，便于排查问题。

## 十一、常见故障排查

### 1. 构建镜像失败：找不到 JAR 包

现象：

```text
COPY failed: no source files were specified
```

原因通常是没有先执行 `mvn package`，或 JAR 包路径与 `Dockerfile` 中的 `ARG JAR_FILE` 不一致。

处理方法：

```bash
mvn clean package -DskipTests
ls -lh target
docker build -t train-java-demo:1.0.0 .
```

### 2. 容器启动后立即退出

查看退出状态：

```bash
docker ps -a
docker logs --tail 200 train-java-demo
```

重点关注以下错误：

- `no main manifest attribute`：JAR 包不是可运行 JAR。
- `UnsupportedClassVersionError`：运行镜像中的 Java 版本低于编译版本。
- `Port already in use`：应用内部端口被重复占用。
- `Cannot connect to database`：数据库地址、账号、密码或网络配置错误。

### 3. 端口映射后无法访问

先确认容器是否运行：

```bash
docker ps
```

再确认端口映射：

```bash
docker port train-java-demo
```

最后从宿主机访问：

```bash
curl -v http://127.0.0.1:18080/health
```

如果宿主机访问成功但外部浏览器失败，应检查平台安全组、端口开放规则和访问地址是否正确。

### 4. 容器名称冲突

现象：

```text
Conflict. The container name "/train-java-demo" is already in use
```

处理方法：

```bash
docker ps -a | grep train-java-demo
docker stop train-java-demo
docker rm train-java-demo
```

删除容器前应确认该容器确实属于本次实验，不要删除不认识的服务容器。

### 5. 镜像版本混乱

查看本地镜像：

```bash
docker images | grep train-java-demo
```

建议每次提交实验时记录镜像标签和构建时间。重新构建后，如果仍然使用旧标签，应确认容器是否已经重新创建，否则运行的可能还是旧版本。

## 十二、实验任务

### 任务 1：完成 Java 程序打包

要求：

- 能成功执行构建命令。
- 能在 `target` 或 `build/libs` 目录看到可运行 JAR 包。
- 在报告中记录 JAR 包名称和大小。

### 任务 2：编写 Dockerfile 并构建镜像

要求：

- `Dockerfile` 能正常构建。
- 镜像名称符合 `业务名:版本号` 格式。
- 在报告中说明 `FROM`、`COPY`、`EXPOSE`、`ENTRYPOINT` 的作用。

### 任务 3：启动容器并验证接口

要求：

- 容器名称固定为 `train-java-demo`。
- 宿主机端口使用 `18080`。
- `/health` 接口访问成功。
- 提交 `docker ps`、`docker logs`、`curl` 结果截图。

### 任务 4：完成一次故障排查记录

学生应主动记录至少一个部署问题，内容包括：

1. 错误现象。
2. 执行的排查命令。
3. 日志或命令输出证据。
4. 根因分析。
5. 解决方法。

### 任务 5：可选扩展：使用 Docker Compose

完成 `compose.yaml` 编写，并能使用以下命令启动、查看和停止服务：

```bash
docker compose up -d
docker compose ps
docker compose logs --tail 100
docker compose down
```

## 十三、提交要求

本实验需提交：

1. Java 项目构建成功截图。
2. `Dockerfile` 文件内容。
3. 镜像构建命令和 `docker images` 输出截图。
4. 容器启动命令和 `docker ps` 输出截图。
5. 健康检查接口访问成功截图。
6. 日志查看结果截图。
7. 至少一条故障排查记录。
8. 如果完成 Docker Compose 扩展，提交 `compose.yaml` 和启动结果截图。

## 十四、评分重点

| 评分项 | 说明 |
| --- | --- |
| 构建过程 | 能正确生成可运行 JAR 包 |
| 镜像规范 | `Dockerfile` 结构清晰，镜像标签明确 |
| 容器运行 | 容器能稳定启动，端口映射正确 |
| 访问验证 | 能通过 `curl` 或浏览器访问健康检查接口 |
| 日志排查 | 能根据日志定位至少一个问题 |
| 配置理解 | 能说明环境变量、端口映射和日志挂载的作用 |
| 报告质量 | 命令、截图、结论完整，描述清楚 |

## 十五、常见问答

### Q1：Dockerfile 应该放在哪里？

通常放在 Java 项目根目录，也就是 `pom.xml` 或 `build.gradle` 同级目录。这样构建镜像时可以直接复制项目构建产物。

### Q2：为什么容器内端口是 8080，访问时却用 18080？

`8080` 是应用在容器内部监听的端口，`18080` 是宿主机暴露给外部访问的端口。`-p 18080:8080` 表示访问宿主机 `18080` 会转发到容器内 `8080`。

### Q3：修改代码后为什么访问结果没有变化？

修改代码后需要重新构建 JAR 包、重新构建镜像，并删除旧容器后再启动新容器。只修改源代码不会自动更新正在运行的容器。

### Q4：如何确认容器运行的是哪个镜像版本？

执行：

```bash
docker inspect train-java-demo --format '{{.Config.Image}}'
```

输出结果应与实验报告中的镜像标签一致。

### Q5：生产环境是否应该把数据库密码写进 Dockerfile？

不应该。`Dockerfile` 会进入镜像构建历史，敏感配置不应写入镜像。应通过环境变量、密钥管理服务或平台配置注入。
