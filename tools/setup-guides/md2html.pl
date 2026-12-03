#!/usr/bin/perl
# Minimal Markdown to HTML for the setup guides: ##/### headings (with ids and a table of
# contents), paragraphs, single-level - and 1. lists, fenced code, inline code, **bold**, *italic*,
# [links](url) and bare URLs. Fills TITLE, DESCRIPTION, PAGE (the output file name, for the
# canonical link), INTRO, TOC and BODY in a template.
# Run through generate.sh, which feeds it the output of adapt.pl.
# Usage: perl md2html.pl in.md template.html out.html "Title" "Description"
use strict;
use warnings;

die "Usage: perl md2html.pl in.md template.html out.html \"Title\" \"Description\"\n" unless @ARGV == 5;
my ($in, $tpl, $out, $title, $desc) = @ARGV;
open(my $fh, '<:raw', $in) or die "$in: $!";
my @lines = map { s/\r?\n$//r } <$fh>;
close $fh;

sub esc { my $s = shift; $s =~ s/&/&amp;/g; $s =~ s/</&lt;/g; $s =~ s/>/&gt;/g; $s =~ s/"/&quot;/g; return $s; }

sub slug {
  my $s = lc shift;
  $s =~ s/[^a-z0-9]+/-/g;
  $s =~ s/^-|-$//g;
  return $s;
}

sub link_attrs {
  my $u = shift;
  return $u =~ m{^https?://} ? ' target="_blank" rel="noopener"' : '';
}

sub inline {
  my $s = shift;
  my @keep;
  my $hold = sub { push @keep, shift; return "\x00" . $#keep . "\x00"; };
  # Code spans first, so nothing inside them is formatted or linked.
  $s =~ s/`([^`]+)`/$hold->('<code>' . esc($1) . '<\/code>')/ge;
  # Markdown links.
  $s =~ s/\[([^\]]+)\]\(([^)\s]+)\)/$hold->('<a href="' . esc($2) . '"' . link_attrs($2) . '>' . esc($1) . '<\/a>')/ge;
  # Bare URLs (trailing punctuation stays outside the link).
  $s =~ s{(https?://[^\s<>()"]*[^\s<>()".,;:!?])}{$hold->('<a href="' . esc($1) . '"' . link_attrs($1) . '>' . esc($1) . '</a>')}ge;
  $s = esc($s);
  $s =~ s/\*\*(.+?)\*\*/<b>$1<\/b>/g;
  $s =~ s/(?<![\w*])\*(?!\s)(.+?)(?<!\s)\*(?![\w*])/<i>$1<\/i>/g;
  $s =~ s/\x00(\d+)\x00/$keep[$1]/g while $s =~ /\x00\d+\x00/;
  return $s;
}

my @body;
my @toc;
my @para;
my $list = '';
my $in_code = 0;
my @code;
my $h2 = '';

my $flush_para = sub {
  if (@para) { push @body, '<p>' . inline(join(' ', @para)) . '</p>'; @para = (); }
};
my $close_list = sub {
  if ($list) { push @body, "</$list>"; $list = ''; }
};

for my $line (@lines) {
  if ($in_code) {
    if ($line =~ /^```/) {
      push @body, '<pre>' . join("\n", map { esc($_) } @code) . '</pre>';
      @code = ();
      $in_code = 0;
    } else {
      push @code, $line;
    }
    next;
  }
  if ($line =~ /^```/) { $flush_para->(); $close_list->(); $in_code = 1; next; }
  if ($line =~ /^\s*$/) { $flush_para->(); $close_list->(); next; }
  if ($line =~ /^# /) { next; }  # page title comes from the template
  if ($line =~ /^(#{2,3}) (.+)$/) {
    $flush_para->(); $close_list->();
    my ($level, $text) = (length $1, $2);
    my $id = $level == 2 ? slug($text) : slug("$h2 $text");
    if ($level == 2) {
      $h2 = $text;
      push @toc, '<li><a href="#' . $id . '">' . inline($text) . '</a></li>';
      push @body, '<h3 class="guide-section" id="' . $id . '">' . inline($text)
        . ' <a class="top-link" href="#top">&uarr; top</a></h3>';
    } else {
      push @body, '<h4 id="' . $id . '">' . inline($text) . '</h4>';
    }
    next;
  }
  if ($line =~ /^(-|\d+\.) (.*)$/) {
    my ($type, $item) = ($1 eq '-' ? 'ul' : 'ol', $2);
    $flush_para->();
    if ($list ne $type) { $close_list->(); push @body, "<$type>"; $list = $type; }
    push @body, '<li>' . inline($item) . '</li>';
    next;
  }
  if ($list && $line =~ /^\s+(\S.*)$/) {   # continuation of the previous list item
    my $more = inline($1);
    $body[-1] =~ s{</li>$}{ $more</li>};
    next;
  }
  $close_list->();
  push @para, $line;
}
$flush_para->(); $close_list->();
die "Unclosed code block in $in\n" if $in_code;

open(my $th, '<:raw', $tpl) or die "$tpl: $!";
my $html = do { local $/; <$th> };
close $th;
$html =~ s/\r\n/\n/g;
my ($first) = grep { $body[$_] =~ /class="guide-section"/ } 0 .. $#body;
my @intro = splice(@body, 0, $first);
my ($page) = $out =~ m{([^/\\]+)$};
my %fill = (TITLE => esc($title), DESCRIPTION => esc($desc), PAGE => esc($page),
  INTRO => join("\n", @intro),
  # The <ol> is written here, not in the template, so the template holds no text inside a list.
  TOC => join("\n", '          <ol>', @toc, '          </ol>'), BODY => join("\n", @body));
$html =~ s/\{\{(\w+)\}\}/exists $fill{$1} ? $fill{$1} : die "Unknown placeholder $1\n"/ge;
$html =~ s/\n/\r\n/g;
open(my $o, '>:raw', $out) or die "$out: $!";
print $o $html;
close $o;
