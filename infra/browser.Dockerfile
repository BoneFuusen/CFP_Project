FROM mcr.microsoft.com/playwright:v1.56.1-noble
WORKDIR /web
COPY apps/web/package*.json .
RUN npm ci --no-audit
COPY apps/web .
CMD ["npm","test"]
