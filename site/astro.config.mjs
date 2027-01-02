import { defineConfig, passthroughImageService } from 'astro/config';
import starlight from '@astrojs/starlight';

const docsBase = process.env.DOCS_BASE ?? '/owly-mobile';

export default defineConfig({
  site: 'https://averyfreeman.github.io',
  base: docsBase,
  image: {
    service: passthroughImageService(),
  },
  integrations: [
    starlight({
      title: 'Owly Mobile',
      description:
        'Native Android (Kotlin/Compose) and iOS (Swift/SwiftUI) mobile clients for the Owly AI assistant platform.',
      logo: {
        src: './src/assets/owly-mascot.png',
        alt: 'Owly mascot',
      },
      favicon: '/favicon.ico',
      head: [
        { tag: 'link', attrs: { rel: 'shortcut icon', href: `${docsBase}/favicon.ico` } },
        { tag: 'meta', attrs: { name: 'theme-color', content: '#1E293B' } },
      ],
      customCss: ['./src/styles/custom.css'],
      social: [
        {
          icon: 'github',
          label: 'GitHub',
          href: 'https://github.com/averyfreeman/owly-mobile',
        },
      ],
      sidebar: [
        {
          label: 'Guides',
          items: [
            { label: 'Getting Started', slug: 'guides/getting-started' },
            { label: 'Parity Roadmap (M1–M6)', slug: 'guides/parity-roadmap' },
            { label: 'Security & Auth', slug: 'guides/security-and-auth' },
          ],
        },
        {
          label: 'Architecture',
          items: [
            { label: 'Architecture Blueprint', slug: 'architecture/blueprint' },
          ],
        },
        {
          label: 'Reference',
          items: [
            { label: 'Kotlin Client Reference', slug: 'reference/kotlin-client' },
            { label: 'OpenAPI Parity Reference', slug: 'reference/openapi' },
          ],
        },
        {
          label: 'Owly Ecosystem',
          items: [
            { label: 'Owly Backend Docs', link: 'https://averyfreeman.github.io/owly-backend/' },
            { label: 'Owly Web Docs', link: 'https://averyfreeman.github.io/owly-web/' },
            { label: 'Owly Desktop Docs', link: 'https://averyfreeman.github.io/owly-desktop/' },
            { label: 'Owly Mobile Docs', link: 'https://averyfreeman.github.io/owly-mobile/' },
          ],
        },
      ],
    }),
  ],
});
