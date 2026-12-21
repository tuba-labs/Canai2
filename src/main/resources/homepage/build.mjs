// Node 20+. Read only regular generated files and write into a new deployment directory.
import { copyFile, mkdir, readdir, readFile, writeFile } from "node:fs/promises";
import { join } from "node:path";
import { fileURLToPath } from "node:url";

const project = fileURLToPath(new URL(".", import.meta.url));
const [, , blog, output] = process.argv;
if (!blog || !output) throw new Error("Usage: node website/build.mjs BLOG_CHECKOUT NEW_OUTPUT");

async function entries(directory, pattern, directories = false) {
  return (await readdir(directory, { withFileTypes: true }))
    .filter(file => (directories ? file.isDirectory() : file.isFile()) && pattern.test(file.name))
    .map(file => file.name).sort();
}

const sources = await entries(project, /^[a-zA-Z0-9_-]+\.(html|css)$/);
const asset = /^CA-\d{6}-[A-Z2-9]{6}(?:-details\.html|\.html|-\d+-\d+\.png)$/;
const roots = await entries(blog, /^(index\.html|blog\.css|articles\.json)$/);
if (!sources.includes("index.html") || !roots.includes("index.html") || !roots.includes("blog.css")) {
  throw new Error("Check website/index.html and the canai-blog checkout.");
}

const posts = new Set(await entries(blog, asset));
const finding = /^dream-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}\.html$/;
for (const name of await entries(blog, finding)) posts.add(name);
for (const year of await entries(blog, /^20\d\d$/, true)) {
  for (const month of await entries(join(blog, year), /^(0[1-9]|1[0-2])$/, true)) {
    for (const name of await entries(join(blog, year, month), asset)) {
      posts.add(year + "/" + month + "/" + name);
    }
  }
}

const pages = [["index.html", "Home"]];
for (const file of sources) {
  if (file !== "index.html" && file.endsWith(".html")) {
    const label = file.slice(0, -5).replace(/[-_]+/g, " ");
    pages.push([file, label.charAt(0).toUpperCase() + label.slice(1)]);
  }
}
pages.push(["devblog/", "Development log"]);

function navigation(current, prefix) {
  const links = pages.map(([path, label]) => {
    const active = path === current ? ' aria-current="page"' : "";
    return `<a href="${prefix}${path}"${active}>${label}</a>`;
  });
  return '<nav aria-label="Project">' + links.join("\n") + "</nav>";
}

const entities = { amp: "&", lt: "<", gt: ">", quot: '"', apos: "'" };
function escape(text) {
  return text.replace(/[&<>"']/g, c => "&#" + c.charCodeAt(0) + ";");
}

// Older generated branches have only the public HTML index and article paragraphs.
function plain(text) {
  return text.replace(/<[^>]*>/g, "").replace(/&(amp|lt|gt|quot|apos|#\d+);/g, (_, key) =>
    entities[key] ?? String.fromCodePoint(Number(key.slice(1))));
}

async function catalog() {
  if (roots.includes("articles.json")) return JSON.parse(await readFile(join(blog, "articles.json"), "utf8"));
  const index = await readFile(join(blog, "index.html"), "utf8");
  return index.split("<li>").slice(1).map(row => {
    const published = row.match(/<time datetime="([^"]+)"/)?.[1];
    const link = row.match(/<h2><a href="([^"]+)">([\s\S]*?)<\/a>/);
    return { published, path: link?.[1], title: plain(link?.[2] ?? "") };
  });
}

async function preview(post) {
  let text = post.preview;
  if (!text) {
    const html = await readFile(join(blog, post.path), "utf8");
    const section = html.split("<section>").at(-1);
    text = plain(section.match(/<p>([\s\S]*?)<\/p>/)?.[1] ?? "");
  }
  const chars = Array.from(text.trim().replace(/\s+/g, " "));
  return escape(chars.length > 160 ? chars.slice(0, 159).join("").trimEnd() + "…" : chars.join(""));
}

async function updates() {
  const newest = new Map();
  for (const post of await catalog()) {
    const ticket = post.path?.match(/(CA-\d{6}-[A-Z2-9]{6})\.html$/)?.[1];
    if (ticket && posts.has(post.path) && typeof post.title === "string"
        && Number.isFinite(Date.parse(post.published))) newest.set(ticket, post);
  }
  const recent = [...newest.values()].sort((a, b) => Date.parse(b.published) - Date.parse(a.published));
  if (!recent.length) return "<p>No updates yet. Check back for the first post.</p>";
  const items = [];
  for (const post of recent.slice(0, 3)) {
    const day = new Date(post.published);
    const date = day.toLocaleDateString("en-GB", { dateStyle: "medium", timeZone: "UTC" });
    items.push(`<li><time datetime="${day.toISOString()}">${date}</time>
      <h3><a href="devblog/${post.path}">${escape(post.title)}</a></h3>
      <p>${await preview(post)}</p></li>`);
  }
  return '<ol class="recent">' + items.join("\n") + "</ol>";
}

const latest = await updates();
await mkdir(output);
const destination = join(output, "devblog");
await mkdir(destination);
for (const name of sources) {
  const source = join(project, name);
  const target = join(output, name);
  if (!name.endsWith(".html")) {
    await copyFile(source, target);
    continue;
  }
  const html = await readFile(source, "utf8");
  const page = html.replace("<!-- navigation -->", () => navigation(name, ""))
    .replace("<!-- latest-updates -->", () => name === "index.html" ? latest : "");
  await writeFile(target, page);
}

await copyFile(join(blog, "blog.css"), join(destination, "blog.css"));
for (const name of ["index.html", ...posts]) {
  const source = join(blog, name);
  const target = join(destination, name);
  const nested = name.includes("/");
  if (nested) await mkdir(join(target, ".."), { recursive: true });
  if (name.endsWith(".png")) {
    await copyFile(source, target);
    if (!nested) await copyFile(source, join(output, name));
    continue;
  }
  const html = await readFile(source, "utf8");
  const nav = /<nav>.*?<\/nav>/s;
  await writeFile(target, html.replace(nav, navigation("devblog/", nested ? "../../../" : "../")));
  // Preserve old standalone URLs without changing the standalone branch or owner pages.
  if (!nested && name !== "index.html" && !sources.includes(name)) {
    await writeFile(join(output, name), html.replace(nav, navigation("devblog/", ""))
      .replace('href="blog.css"', 'href="devblog/blog.css"')
      .replace('href="index.html">All updates', 'href="devblog/">All updates'));
  }
}
