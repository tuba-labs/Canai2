// No dependencies. Run with Node 20+ and a fresh output directory.
import { mkdir, readdir, readFile, writeFile, copyFile } from "node:fs/promises";
import { join } from "node:path";
import { fileURLToPath } from "node:url";

const project = fileURLToPath(new URL(".", import.meta.url));
const [, , blog, output] = process.argv;
if (!blog || !output) throw new Error("Usage: node website/build.mjs BLOG_CHECKOUT NEW_OUTPUT");

async function files(directory, allowed) {
  return (await readdir(directory, { withFileTypes: true }))
    .filter(file => file.isFile() && allowed.test(file.name))
    .map(file => file.name).sort();
}

const sources = await files(project, /^[a-zA-Z0-9_-]+\.(html|css)$/);
const posts = await files(blog, /^(index\.html|blog\.css|CA-[A-Z0-9-]+(-details)?\.(html|png))$/);
if (!sources.includes("index.html") || !posts.includes("index.html") || !posts.includes("blog.css")) {
  throw new Error("Check website/index.html and the canai-blog checkout.");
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

async function build(directory, names, destination, isBlog) {
  for (const name of names) {
    const source = join(directory, name);
    const target = join(destination, name);
    if (!name.endsWith(".html")) {
      await copyFile(source, target);
      continue;
    }
    const html = await readFile(source, "utf8");
    const marker = isBlog ? /<nav>.*?<\/nav>/s : "<!-- navigation -->";
    const nav = isBlog ? navigation("devblog/", "../") : navigation(name, "");
    const page = html.replace(marker, nav);
    if (page === html) throw new Error("Missing navigation in " + name);
    await writeFile(target, page);
  }
}

// Never clear an existing directory or copy checkout metadata into the artifact.
await mkdir(output);
await mkdir(join(output, "devblog"));
await build(project, sources, output, false);
await build(blog, posts, join(output, "devblog"), true);
