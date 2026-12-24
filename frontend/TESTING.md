# 实训助教前端联调

## 启动

按[本地启动说明](../README.md#本地启动)启动后端，在仓库根目录执行以下命令。

```bash
cd frontend
npm install
npm run dev
```

打开 Vite 输出的地址，默认是 `http://localhost:5173`。开发服务器将 `/api` 开头的请求转发到 `http://localhost:9090`，保留完整路径。后端上下文路径为 `/api/ragent`。

## 验证页面和请求

1. 使用管理员账号登录，从聊天侧栏进入「管理后台」，打开知识库管理。浏览器网络面板中的 `GET /api/ragent/knowledge-base` 应返回知识库列表，空列表也表示请求成功。
2. 按[实训问答快速验证](../docs/quick-start.md)导入课程资料，返回聊天页提问。检查 `/api/ragent/rag/v3/chat` 的响应类型为 `text/event-stream`，页面应逐步显示回答。
3. 退出后换用成员账号，确认可以提问，访问 `/admin` 时会返回聊天页。

## 常见问题

- 连接被拒绝时，检查后端监听端口是否与 [Vite 代理目标](vite.config.ts)一致。
- 返回 404 时，检查请求路径是否缺少或重复了 `/api/ragent`。
- 提示登录失效时，重新登录后再验证。直接使用未携带登录凭证的请求无法验证知识库列表。
