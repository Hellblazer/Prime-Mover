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

And above what a program prints:

    <!-- output of examples.Bakery -->    is all that its main method prints
    <!-- in the output of examples.Embedded --> is a part of it

The test also compares the data of the two drawings, in `_data`, with what the examples give.

    ./mvnw test -pl demo -am -Dtest=DocsTest -Dsurefire.failIfNoSpecifiedTests=false

## Look at it

With Ruby, and a Gemfile outside this folder that has `gem "github-pages"`:

    bundle exec jekyll serve --source docs

## When 1.1.0 is released

In `_config.yml`, set `version_described` to it and remove `unreleased`. This drops the notes about building from source.

Releases are in GitHub Packages, so the XML in `index.md` and in the post on builds then needs the repository, and readers need a token. The README of the project shows both.
