import { AxiosInstance, AxiosResponse, InternalAxiosRequestConfig } from 'axios';
import {createLogger, transports, format} from 'winston';
import { MESSAGE } from 'triple-beam';
import stringify from 'safe-stable-stringify';
import { fhLog} from 'featurehub-javascript-node-sdk';

const httpAwareJsonFormatter = format((info) => {
  const json: any = {};

  if (info.message) {
    json['@message'] = info.message;
    delete info.message;
  }

  if (info.timestamp) {
    json['@timestamp'] = info.timestamp;
    delete info.timestamp;
  }

  let http;
  if (info.http) {
    http = info.http;
    delete info.http;
  }

  if (info.level) {
    json['@level'] = info.level;
    delete info.level;
  }

  json['@timestamp'] = new Date().toISOString()

  // any extra fields
  json['@fields'] = info;

  let msg = stringify(json);

  if (http) {
    msg = msg.substring(0, msg.length - 1) + ', http: ' + http + '}';
  }

  // @ts-ignore
  info[MESSAGE] = msg;

  return info;
});

export const logger = createLogger({
  level: process.env.LOG_LEVEL || 'verbose',
  format: format.combine(
    format.splat(),
    httpAwareJsonFormatter()
  ),
  defaultMeta: {service: 'e2e-sdk-testing'},
  transports: [
    //
    // - Write all logs with level `error` and below to `error.log`
    // - Write all logs with level `verbose` and below to `combined.log`
    //
    new transports.File({filename:  'logs/error.log', level: 'error'} as transports.FileTransportOptions),
    new transports.File({filename: 'logs/combined.log', level: 'verbose'} as transports.FileTransportOptions),
  ],
});

fhLog.error = (...args: any[]) => {
  logger.log({level: 'error', message: args.join(" "), sdkTrace: true});
};

fhLog.log = (...args: any[]) => {
  logger.log({level: 'info', message: args.join(" "), sdkTrace: true});
};

fhLog.trace = (...args: any[]) => {
  logger.log({level: 'error', message: args?.map(o => (typeof o === 'string') ? o : JSON.stringify(o)?.replace('"', "'")).join(" "), sdkTrace: true});
};

if (process.env.DEBUG) {
  logger.add(new transports.Console({
    format: format.combine(
      format.splat(),
      format.metadata()
    ),
  } as transports.ConsoleTransportOptions));
}

/*
 * Now we need to ensure we can track all HTTP request/responses if we need to. This
 * code always logs all requests/responses in verbose mode, and error returns are logged
 * in the error mode.
 */

// credentials are never written to the logs: a bearer header keeps only its scheme, and a personal access token in a
// response body (when one is made) only its hint. Copies, so what the steps check is left as it was.
const redacted = '<redacted>';

function redactHeaders(headers: any): any {
  if (!headers) return headers;
  const copy = JSON.parse(JSON.stringify(headers));
  for (const key of Object.keys(copy)) {
    if (key.toLowerCase() === 'authorization' && typeof copy[key] === 'string') {
      copy[key] = copy[key].replace(/^(\S+\s+).*$/, `$1${redacted}`);
    }
  }
  return copy;
}

function redactData(data: any): any {
  if (data && typeof data === 'object' && typeof data.token === 'string' && data.token.startsWith('fhp_')) {
    return {...data, token: redacted};
  }
  return data;
}

export const responseToRecord = function (response: AxiosResponse) {
  const reqConfig = response.config;
  if (reqConfig.url.endsWith('/mr-api/login')) return undefined;
  return {
    type: 'response',
    status: response.status,
    statusText: response.statusText,
    headers: response.headers,
    data: redactData(response.data),
    request: {
      headers: redactHeaders(reqConfig.headers),
      method: reqConfig.method,
      data: reqConfig.data,
      url: reqConfig.url,
    }
  };
};

export function axiosLoggingAttachment(axiosInstances: Array<AxiosInstance>) {
  axiosInstances.forEach((axios) => {
    axios.interceptors.response.use((resp: AxiosResponse) => {
      const responseToLog = responseToRecord(resp);
      if (responseToLog !== undefined) {
        logger.log({level: 'verbose', message: 'response:', http: JSON.stringify(responseToLog, undefined, 2)});
      }
      return resp;
    }, (error) => {
      if (error.response) {
        logger.log({
          level: 'error',
          message: 'response rejected:',
          http: JSON.stringify(responseToRecord(error.response), undefined, 2)
        });
      }
      return Promise.reject(error);
    });

    axios.interceptors.request.use((reqConfig: InternalAxiosRequestConfig) => {
      const req = {
        type: 'request',
        headers: redactHeaders(reqConfig.headers),
        method: reqConfig.method,
        data: reqConfig.data,
        url: reqConfig.url,
      };
      logger.log({level: 'verbose', message: 'request', http: JSON.stringify(req, undefined, 2)});
      return reqConfig;
    }, (error) => Promise.reject(error));
  });
}


