// SPDX-License-Identifier: GPL-3.0-or-later
//! Read-only, offline summary of one OpenPnP startup. No GUI, Java or hardware API.
#![forbid(unsafe_code)]

use std::env;
use std::fmt::Write;
use std::fs;
use std::process::ExitCode;

type Result<T> = std::result::Result<T, &'static str>;
const PREFIX: &str = "[startup] stage=";
const PROBE_HEADER: &str = "OpenPnP 启动采样";

#[derive(Debug)]
struct Step<'a> {
    name: &'a str,
    delta: u64,
    total: u64,
}

fn number(text: &str) -> Result<u64> {
    text.parse().map_err(|_| "计时或计数值无效")
}

fn rows(text: &str) -> Result<Vec<Step<'_>>> {
    let mut steps = Vec::new();
    let mut previous = 0;
    for line in text.lines() {
        let Some((_, row)) = line.split_once(PREFIX) else { continue };
        let (name, times) = row.split_once(" delta_us=").ok_or("缺少阶段增量")?;
        if !(name.starts_with("frame.") || name.starts_with("app.") || name.starts_with("config."))
            || !name.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'.' || b == b'_')
        {
            return Err("阶段标识无效");
        }
        if !steps.is_empty() && name == "app.beansBinding" {
            return Err("文件包含多次启动，请只保留一次启动的计时记录");
        }
        let (delta, total) = times.trim_end().split_once(" total_us=").ok_or("缺少累计时间")?;
        let delta = number(delta)?;
        let total = number(total)?;
        let elapsed = total.checked_sub(previous).ok_or("累计时间倒退，请检查是否混合多次启动")?;
        // The producer floors both time values independently to whole microseconds.
        if !steps.is_empty() && (elapsed < delta || elapsed - delta > 1) {
            return Err("计时增量不匹配，可能缺失了中间记录");
        }
        if delta > total {
            return Err("阶段增量超过累计时间");
        }
        previous = total;
        steps.push(Step { name, delta, total });
    }
    if steps.is_empty() {
        return Err("没有找到受支持的启动记录");
    }
    Ok(steps)
}

fn millis(us: u64) -> String {
    format!("{}.{:03}", us / 1000, us % 1000)
}

fn timeline(input: &str) -> Result<String> {
    let mut steps = rows(input)?;
    let mut out = String::from("源码计时（毫秒，从应用入口计）\n");
    let mut complete = true;
    for (name, label) in [
        ("frame.firstPaint", "主窗体首次绘制返回"),
        ("app.startupScript", "启动脚本返回"),
    ] {
        if let Some(step) = steps.iter().find(|s| s.name == name) {
            writeln!(out, "{label}  {}", millis(step.total)).unwrap();
        } else {
            complete = false;
        }
    }
    if steps.iter().any(|s| s.name == "app.startupFailed") {
        out.push_str("启动任务失败，仅列出已有记录。\n");
    } else if !complete || steps[0].name != "app.beansBinding" {
        out.push_str("记录不完整，请核对起点、首绘和脚本完成标记。\n");
    }
    steps.sort_by_key(|step| std::cmp::Reverse(step.delta));
    out.push_str("相邻计时点之间耗时最长的五段（结束标记）\n");
    for step in steps.iter().take(5) {
        writeln!(out, "{} ms  {}", millis(step.delta), step.name).unwrap();
    }
    Ok(out)
}

fn probe(input: &str) -> Result<String> {
    let mut out = String::from("独立探针（毫秒，主窗口打开与绘制完成是不同事件）\n");
    let mut found_window = false;
    let mut counts = Vec::new();
    let mut expected = None;
    let mut status = None;
    let mut table = false;
    for line in input.lines() {
        if let Some(s) = line.strip_prefix("status=") {
            if status.replace(s).is_some() {
                return Err("每次只分析一份采样报告");
            }
            table = false;
            continue;
        }
        let Some((key, value)) = line.split_once('\t') else { continue };
        if key == "采样次数" {
            table = true;
        } else if table {
            if value.is_empty() || value.chars().any(char::is_control) {
                return Err("采样阶段名称无效");
            }
            counts.push((number(key)?, value));
        } else if key == "采样点数" {
            expected = Some(number(value)?);
        } else if matches!(key, "启动器至 Java 探针估算（毫秒）" | "启动器至主窗口打开估算（毫秒）"
                           | "主窗口打开事件（毫秒）" | "首次主窗口绘制事件分发（毫秒）") {
            if value == "未观测到" {
                writeln!(out, "{key}  未观测到").unwrap();
            } else {
                writeln!(out, "{key}  {}", number(value)?).unwrap();
                found_window |= key == "主窗口打开事件（毫秒）";
            }
        }
    }
    match status {
        Some("TIMEOUT") => out.push_str("未捕获到主窗口打开事件，采样超时。\n"),
        Some("INCOMPLETE") | None => {
            out.push_str("采样中断或仍在运行，尚无完整统计。\n");
            return Ok(out);
        }
        Some("OPENED") if found_window => (),
        _ => return Err("报告状态无效或打开事件记录缺失"),
    }
    let measured = counts.iter().try_fold(0_u64, |sum, x| sum.checked_add(x.0))
        .ok_or("累计样本数溢出")?;
    if expected != Some(measured) {
        return Err("采样点总数与分组计数不符");
    }
    writeln!(out, "共 {measured} 个样本。下列次数含等待，不能换算成精确耗时。").unwrap();
    counts.sort_by_key(|x| std::cmp::Reverse(x.0));
    for (n, label) in counts.iter().take(5) {
        writeln!(out, "{n} 次  {label}").unwrap();
    }
    Ok(out)
}

fn summarize(text: &str) -> Result<String> {
    let text = text.trim_start_matches('\u{feff}');
    if text.starts_with(PROBE_HEADER) {
        probe(text)
    } else {
        timeline(text)
    }
}

fn run() -> Result<String> {
    let mut paths = env::args_os().skip(1);
    let path = paths.next().ok_or("用法：startup-summary <一份日志或探针报告>")?;
    if paths.next().is_some() {
        return Err("每次只分析一个文件");
    }
    let bytes = fs::read(path).map_err(|_| "无法读取指定文件")?;
    // Native Windows log prefixes may be encoded in a legacy code page.
    // The embedded [startup] record itself uses ASCII only.
    summarize(&String::from_utf8_lossy(&bytes))
}

fn main() -> ExitCode {
    match run() {
        Ok(report) => {
            print!("{report}");
            ExitCode::SUCCESS
        }
        Err(error) => {
            eprintln!("{error}");
            ExitCode::FAILURE
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const EXAMPLE: &str = "\u{feff}OpenPnP 启动采样 | 样例\r\n\
        47\t主窗体构造或布局\r\n\
        主窗口打开事件（毫秒）\t448\r\n\
        首次主窗口绘制事件分发（毫秒）\t未观测到\r\n\
        采样点数\t28\r\n采样次数\t阶段\r\n\
        1\t未归类\r\n27\t主窗体构造或布局\r\nstatus=OPENED\r\n";

    #[test]
    fn accepts_prefixes_rounding_and_out_of_order_paint() {
        let text = "time INFO [startup] stage=app.beansBinding delta_us=2400 total_us=2400\r\n\
            unrelated log entry\r\n\
            INFO [startup] stage=frame.firstPaint delta_us=2 total_us=2403\r\n\
            INFO [startup] stage=app.startupScript delta_us=10 total_us=2413\r\n";
        let out = summarize(text).unwrap();
        assert!(out.contains("主窗体首次绘制返回  2.403"));
        assert!(out.contains("启动脚本返回  2.413"));
        assert!(out.find("2.400 ms").unwrap() < out.find("0.010 ms").unwrap());
        assert!(!out.contains("unrelated"));
    }

    #[test]
    fn rejects_invalid_or_mixed_timelines() {
        let start = "[startup] stage=app.beansBinding delta_us=5 total_us=5\n";
        assert!(summarize(&start.repeat(2)).is_err());
        assert!(summarize(&format!("{start}[startup] stage=app.frameBuilt delta_us=4 total_us=4")).is_err());
        assert!(summarize(&format!("{start}[startup] stage=app.frameBuilt delta_us=1 total_us=111")).is_err());
        assert!(summarize("unrelated").is_err());
    }

    #[test]
    fn shows_failed_startup_without_claiming_paint() {
        let text = "[startup] stage=app.startupFailed delta_us=5 total_us=5";
        let out = summarize(text).unwrap();
        assert!(out.contains("启动任务失败"));
        assert!(!out.contains("主窗体首次绘制返回"));
    }

    #[test]
    fn accepts_bom_and_crlf_and_preserves_sample_units() {
        let out = summarize(EXAMPLE).unwrap();
        assert!(out.contains("27 次  主窗体构造或布局"));
        assert!(!out.contains("27 ms"));
        assert!(out.contains("未观测到"));
        assert!(out.find("27 次").unwrap() < out.find("1 次").unwrap());
    }

    #[test]
    fn reports_timeout_and_never_counts_a_truncated_table() {
        let timeout = EXAMPLE.replace("448", "未观测到").replace("OPENED", "TIMEOUT");
        assert!(summarize(&timeout).unwrap().contains("采样超时"));
        assert!(summarize(&EXAMPLE.replace("status=OPENED", "")).unwrap().contains("采样中断"));
        assert!(summarize(&EXAMPLE.replace("27\t", "99\t")).is_err());
        assert!(summarize(&EXAMPLE.replace("27\t", "18446744073709551615\t")).is_err());
    }
}
