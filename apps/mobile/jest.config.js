process.env.TZ = 'Asia/Jerusalem';
/** Unit tests for platform-independent logic (src/core). Native code is tested on device. */
module.exports = {
  testEnvironment: 'node',
  roots: ['<rootDir>/src/core'],
  transform: { '^.+\\.tsx?$': ['ts-jest', { tsconfig: { rootDir: '.', strict: true, esModuleInterop: true, isolatedModules: true } }] },
};
