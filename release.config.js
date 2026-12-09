const preset = require('semantic-release-preconfigured-conventional-commits');

module.exports = {
  branches: ['main'],
  tagFormat: 'v${version}',
  plugins: [
    ...preset.plugins.filter((plugin) => plugin !== '@semantic-release/changelog'),
    ['@semantic-release/github', {
      assets: [
        'account-service/build/libs/account-service.jar',
        'session-service/build/libs/session-service.jar',
        'delivery-service/build/libs/delivery-service.jar',
        'api-gateway/build/libs/api-gateway.jar',
        '*/doc/*.yaml',
      ],
    }],
    ['@semantic-release/exec', {
      prepareCmd: './gradlew "-PforceVersion=${nextRelease.version}" shadowJar',
      publishCmd: 'echo "version=${nextRelease.version}" >> "$GITHUB_OUTPUT"',
    }],
  ],
};
