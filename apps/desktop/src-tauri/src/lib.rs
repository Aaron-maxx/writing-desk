// 写作台桌面客户端：只承载复用 Web 端的界面，不内置任何服务端密钥或模型凭据。
// 服务地址与站点 basic auth 在应用设置里配置（默认 http://127.0.0.1:3090/write）。

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .plugin(tauri_plugin_http::init())
        .run(tauri::generate_context!())
        .expect("error while running writing-desk desktop");
}
