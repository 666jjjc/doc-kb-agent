# 文档知识库 Agent

这是一个面向实习准备的后端项目：把 PDF、Word、Markdown 和纯文本上传到知识库后，用 Agent 提问。系统会检索原文、调用工具，并在回答里给出出处。没有配置大模型密钥时，会进入演示模式，检索、引用和工具调用记录仍然可用。

项目基于 Java、Spring Boot、Maven 和 MySQL 实现，界面保持简单，重点放在文档处理、检索和 Agent 行为上。

## 功能

- 上传 PDF、`.docx`、Markdown、纯文本，保存原文件和解析后的文本
- 不支持的类型或过大文件会返回明确错误
- 将文档切成文本块并建立检索索引
- 检索结果包含文档名，以及页码或块序号
- 基于知识库回答问题；事实性回答附带文档名、位置和原文摘录
- 知识库没有依据时，明确说明找不到，而不是编造
- Agent 可调用多个工具：检索知识库、列出文档、读取指定段落、总结文档、比较两份文档
- 每轮对话保存工具调用轨迹：工具名、参数、成功或失败、耗时
- 同一会话的多轮记录保存在服务端
- 通过环境变量接入 OpenAI 兼容接口；未配置密钥时自动使用演示模式

## 架构

可以把系统看成四层：

1. **页面**：上传文档、查看列表、提问、查看出处和工具调用记录。
2. **接口层**：Spring Boot 提供上传、文档列表、会话和提问接口。
3. **知识库**：解析文档，切成文本块，写入 MySQL。检索使用 BM25 关键词匹配，不依赖付费向量服务。中文按字和相邻二字切分，英文按单词切分。
4. **Agent**：先由模型或演示模式决定调用哪些工具，再根据工具结果组织回答。会话消息和工具轨迹写入 MySQL。Redis 用来缓存文档列表；Redis 不可用时，系统仍可直接查数据库。

演示模式不访问外部模型。它按问题类型选择工具，例如先检索再读取最相关段落，然后用检索到的原文拼出带引用的回答。配置了模型密钥后，由模型自己决定调用哪些工具，可以连续调用多次再作答。

## 环境要求

- Windows 10/11
- Docker Desktop（中文界面即可）
- 可选：IntelliJ IDEA、JDK 21、Maven，用于本地开发

## 用 Docker Compose 启动（Windows）

1. 安装并打开 Docker Desktop，等到左下角显示引擎已启动。
2. 解压或打开本项目目录。
3. 在该目录空白处按住 Shift 并右键，选择“在此处打开 PowerShell 窗口”。
4. 如需接入真实模型，先复制配置文件：

```powershell
copy .env.example .env
```

然后用记事本打开 `.env`，填写模型地址、密钥和模型名。不填写密钥也可以启动，系统会使用演示模式。

5. 启动：

```powershell
docker compose up --build
```

6. 浏览器打开 [http://localhost:8080](http://localhost:8080)。

停止服务：

```powershell
docker compose down
```

如果 3306、6379 或 8080 端口已被占用，先关掉占用这些端口的程序，再重新启动。

## 配置模型 API

应用读取这些环境变量：

| 变量 | 含义 | 示例 |
| --- | --- | --- |
| `LLM_BASE_URL` | OpenAI 兼容接口地址 | `https://api.openai.com/v1` |
| `LLM_API_KEY` | 接口密钥 | 在服务商控制台创建 |
| `LLM_MODEL` | 模型名 | `gpt-4o-mini` |
| `LLM_DEMO_MODE` | 为 `true` 时强制演示模式 | `false` |

常见兼容地址：

- OpenAI：`https://api.openai.com/v1`
- DeepSeek：`https://api.deepseek.com`
- 通义千问兼容模式：`https://dashscope.aliyuncs.com/compatible-mode/v1`

密钥只放在 `.env` 或系统环境变量中，不要写进代码，也不要提交到 Git。

未设置 `LLM_API_KEY` 时，页面右上角显示“演示模式”。此时回答由检索片段按固定规则生成，引用和工具轨迹仍然完整。

## 演示步骤

项目 `samples` 目录中有示例文件。

1. 打开页面，上传 `samples/实习手册.md`。
2. 再上传 `samples/入职须知.pdf` 或 `samples/项目里程碑.docx`。
3. 提问：`实习津贴是多少？`  
   预期：回答中出现每日 180 元，并引用 `实习手册.md` 的块位置和原文摘录。页面会显示本轮调用了检索等工具。
4. 提问：`公司股票代码是什么？`  
   预期：明确说明知识库中没有找到相关内容。
5. 提问：`有哪些文档？`  
   预期：列出已上传文档，工具轨迹中出现 `list_documents`。
6. 提问：`总结实习手册`  
   预期：给出该文档要点，并引用出处。

刷新页面后，同一会话的历史消息仍会保留。

## 本地开发

1. 启动 MySQL，创建数据库和用户：

```sql
CREATE DATABASE dockb CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER 'dockb'@'localhost' IDENTIFIED BY 'dockb';
GRANT ALL PRIVILEGES ON dockb.* TO 'dockb'@'localhost';
```

2. 可选：启动 Redis。未启动时，把环境变量 `REDIS_ENABLED` 设为 `false`。
3. 在 IDEA 中以 Maven 项目打开，运行 `DocKbAgentApplication`。
4. 或在项目根目录执行：

```powershell
mvn spring-boot:run
```

默认连接 `127.0.0.1:3306` 的 `dockb` 库，用户名和密码都是 `dockb`。

## 测试

```powershell
mvn test
```

测试覆盖上传校验、文档切分、检索引用，以及演示模式下的工具调用循环。测试使用内存数据库，不需要先启动 MySQL。

## 目录说明

- `src/main/java`：后端与 Agent
- `src/main/resources/static`：页面
- `src/test/java`：自动化测试
- `samples`：演示文档
- `docker-compose.yml`：MySQL、Redis 和应用
