# The documentation site

GitHub Pages builds this folder with Jekyll. There is nothing to install or build to add a page.

## Add a post

Add `_posts/YYYY-MM-DD-some-title.md`:

    ---
    title: What it is called
    summary: One or two sentences, shown under the title and in the lists.
    ---
    The text, in Markdown.

It appears on the home page, under Posts and in the feed.

## Add a page

Add `some-page.md`, with a `permalink: /some-page/` besides the title and summary. To put it in the bar at the top, give it a `nav:` number, which is its place there, and a `nav_title:` if the title is too long.

## Code

`DocsTest` in the demo module checks the pages, so that they stay true. Say above each block of Java where it is from:

    <!-- from examples/Bakery.java -->    is in demo/src/main/java, in one piece
    <!-- sketch -->                       is not checked

For code from another module, give the path from the root of the repository.

And above what a program prints:

    <!-- output of examples.Bakery -->    is all that its main method prints
    <!-- in the output of examples.Embedded --> is a part of it
    <!-- in javap -c -p of examples.TicketOffice$Clerk --> is in what javap prints, less offsets and package names

The test also compares the data of the histogram, in `_data`, with what the examples give.

    ./mvnw test -pl demo -am -Dtest=DocsTest -Dsurefire.failIfNoSpecifiedTests=false

## Look at it

With Ruby, and a Gemfile outside this folder that has `gem "github-pages"`:

    bundle exec jekyll serve --source docs

## When a version is released

Once its packages are published, set `version_described` in `_config.yml` to it.

## Check the retry walkthrough

The table and timeline use `_data/retries.csv`. The demo's `DocsTest.retryTrace` records the start, return time and result of each transformed call. It checks the CSV against those observations and the gaps between calls. The slider explains source actions, so several steps can share one timestamp.

With Node, `playwright-core` on the module path and a local Chromium executable, run from the repository root. Point the test at the directory containing the generated `index.html`.

    bundle exec jekyll build --source docs --destination _site
    CHROMIUM=/path/to/chromium node .github/test_trace.cjs _site
