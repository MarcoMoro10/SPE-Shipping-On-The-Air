const preset = require('semantic-release-preconfigured-conventional-commits');

module.exports = {
  branches: ['main'],
  // the preset uses bare versions as tags; the baseline is v1.0.0
  tagFormat: 'v${version}',
  plugins: [
    // no changelog file: without @semantic-release/git it would never be committed, release notes live on GitHub
    ...preset.plugins.filter((plugin) => plugin !== '@semantic-release/changelog'),
    '@semantic-release/github',
  ],
};
