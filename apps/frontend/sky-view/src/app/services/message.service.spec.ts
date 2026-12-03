import {of} from 'rxjs';
import {MessagesService} from '../api-generated/api/messages.service';
import {MessageDTO} from '../api-generated/model/messageDTO';
import {MessagePage} from '../api-generated/model/messagePage';
import {Message, MessageService} from './message.service';

function messagePage(content: MessageDTO[], overrides: Partial<MessagePage> = {}): MessagePage {
  return {
    content,
    empty: content.length === 0,
    first: true,
    last: true,
    number: 0,
    numberOfElements: content.length,
    pageable: {
      offset: 0,
      pageNumber: 0,
      pageSize: 100,
      paged: true,
      sort: {empty: true, sorted: false, unsorted: true},
      unpaged: false,
    },
    size: 100,
    sort: {empty: true, sorted: false, unsorted: true},
    totalElements: content.length,
    totalPages: 1,
    ...overrides,
  };
}

function dtoWith(id: string, text: string): MessageDTO {
  return {...messageDto, id, text};
}

const messageDto: MessageDTO = {
  id: '33333333-3333-3333-3333-333333333333',
  createdTime: '2026-11-05T10:00:00',
  read: false,
  receiverEmail: 'receiver@test.local',
  senderEmail: 'sender@test.local',
  text: 'hello',
};

describe('MessageService', () => {
  it('requests the final received page once and maps its content', () => {
    const getReceivedMessages = jasmine.createSpy('getReceivedMessages').and.returnValue(of(messagePage([messageDto])));
    const messagesService = {getReceivedMessages} as unknown as MessagesService;
    const service = new MessageService(messagesService);

    let messages: Message[] = [];
    service.getReceived().subscribe((result) => (messages = result));

    expect(getReceivedMessages).toHaveBeenCalledTimes(1);
    expect(getReceivedMessages).toHaveBeenCalledOnceWith(0, 100, undefined, 'body', false);
    expect(messages.length).toBe(1);
    expect(messages[0].id).toBe(messageDto.id!);
    expect(messages[0].createdTime).toBe('2026-11-05T10:00:00');
    expect(messages[0].senderEmail).toBe('sender@test.local');
  });

  it('pages through received messages until the last page and concatenates the content', () => {
    const getReceivedMessages = jasmine.createSpy('getReceivedMessages').and.returnValues(
      of(messagePage([messageDto], {last: false, number: 0, totalPages: 2})),
      of(messagePage([dtoWith('44444444-4444-4444-4444-444444444444', 'second')],
        {first: false, last: true, number: 1, totalPages: 2})),
    );
    const messagesService = {getReceivedMessages} as unknown as MessagesService;
    const service = new MessageService(messagesService);

    let messages: Message[] = [];
    service.getReceived().subscribe((result) => (messages = result));

    expect(getReceivedMessages.calls.allArgs()).toEqual([
      [0, 100, undefined, 'body', false],
      [1, 100, undefined, 'body', false],
    ]);
    expect(messages.map((m) => m.text)).toEqual(['hello', 'second']);
  });

  it('requests the final sent page once and maps its content', () => {
    const getSentMessages = jasmine.createSpy('getSentMessages').and.returnValue(of(messagePage([messageDto])));
    const messagesService = {getSentMessages} as unknown as MessagesService;
    const service = new MessageService(messagesService);

    let messages: Message[] = [];
    service.getSent().subscribe((result) => (messages = result));

    expect(getSentMessages).toHaveBeenCalledTimes(1);
    expect(getSentMessages).toHaveBeenCalledOnceWith(0, 100, undefined, 'body', false);
    expect(messages.map((m) => m.text)).toEqual(['hello']);
  });

  it('pages through sent messages until the last page and concatenates the content', () => {
    const getSentMessages = jasmine.createSpy('getSentMessages').and.returnValues(
      of(messagePage([dtoWith('55555555-5555-5555-5555-555555555555', 'first sent')],
        {last: false, number: 0, totalPages: 2})),
      of(messagePage([dtoWith('66666666-6666-6666-6666-666666666666', 'second sent')],
        {first: false, last: true, number: 1, totalPages: 2})),
    );
    const messagesService = {getSentMessages} as unknown as MessagesService;
    const service = new MessageService(messagesService);

    let messages: Message[] = [];
    service.getSent().subscribe((result) => (messages = result));

    expect(getSentMessages.calls.allArgs()).toEqual([
      [0, 100, undefined, 'body', false],
      [1, 100, undefined, 'body', false],
    ]);
    expect(messages.map((m) => m.text)).toEqual(['first sent', 'second sent']);
  });

  it('sends through the generated endpoint with receiver and text', () => {
    const sendMessage = jasmine.createSpy('sendMessage').and.returnValue(of(messageDto));
    const messagesService = {sendMessage} as unknown as MessagesService;
    const service = new MessageService(messagesService);

    let message: Message | undefined;
    service.sendDirect('receiver@test.local', 'hello').subscribe((result) => (message = result));

    expect(sendMessage).toHaveBeenCalledOnceWith(
      {receiverEmail: 'receiver@test.local', text: 'hello'}, 'body', false);
    expect(message!.id).toBe(messageDto.id!);
  });

  it('deletes through the generated endpoint with the message id', () => {
    const deleteMessage = jasmine.createSpy('deleteMessage').and.returnValue(of(undefined));
    const messagesService = {deleteMessage} as unknown as MessagesService;
    const service = new MessageService(messagesService);

    service.deleteMessage(messageDto.id!).subscribe();

    expect(deleteMessage).toHaveBeenCalledOnceWith(messageDto.id!, 'body', false);
  });
});
